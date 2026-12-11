package dev.swapve.mcp

import dev.swapve.station.StationScenario
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.server.StdioServerTransport
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.io.asSink
import kotlinx.io.asSource
import kotlinx.io.buffered
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import tools.jackson.databind.JsonNode
import kotlin.time.Duration.Companion.seconds

/**
 * swapve 의 MCP 서버 — AI 도구가 OCPP 2.1 메시지를 지어내는 대신 공식 스키마로 확인하고,
 * 자기가 고친 CSMS 를 시뮬레이터로 직접 시험하게 한다.
 *
 * stdio 로 말한다. **표준 출력은 프로토콜 통로다** — 이 프로세스의 어떤 코드도 표준 출력에 쓰면
 * 안 된다. 시뮬레이터의 진행 기록은 도구 결과에 실어 돌려준다.
 *
 * ```json
 * { "mcpServers": { "SwapVe": { "command": "/path/to/swapve-mcp-<version>/bin/swapve-mcp" } } }
 * ```
 */
object SwapveMcpServer {

    @JvmStatic
    fun main(args: Array<String>): Unit = runBlocking {
        // 진짜 표준 출력은 프로토콜에만 쓰고, 나머지 System.out 은 표준 오류로 돌린다. SDK 가 끌고 오는
        // kotlin-logging 이 첫 로거를 만들 때 `println` 으로 시작 메시지를 찍는데, 실제 클라이언트로
        // 붙여 보니 그 한 줄이 initialize 응답 앞에 끼어 핸드셰이크가 깨졌다. 그 설정 하나를 끄는
        // 대신 통로를 막는다 — 다음에 표준 출력에 쓰는 라이브러리가 와도 같은 일이 나지 않게.
        val protocolOut = System.out
        System.setOut(System.err)

        val server = create(SwapveTools())
        val transport = StdioServerTransport(
            input = System.`in`.asSource().buffered(),
            output = protocolOut.asSink().buffered(),
        )
        val closed = CompletableDeferred<Unit>()
        server.createSession(transport).onClose { closed.complete(Unit) }
        closed.await()
    }

    /** 도구 다섯을 단 서버. 전송은 붙이지 않는다 — 시험이 다른 전송으로 붙일 수 있게. */
    fun create(tools: SwapveTools): Server {
        val server = Server(
            Implementation(name = "swapve", version = version(), title = "SwapVe"),
            ServerOptions(capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = false))),
        )

        server.addTool(
            name = "list_actions",
            description = "List every OCPP 2.1 action that has an official JSON schema: actions sent as a CALL " +
                "(each has a Request and a Response schema) and actions sent as a SEND. Use it before writing a " +
                "payload, instead of guessing an action name.",
        ) { tools.reply(tools.listActions()) }

        server.addTool(
            name = "get_schema",
            description = "Return the official OCA JSON schema (draft-06) for one OCPP 2.1 message, verbatim. " +
                "Read it before building a payload: there are no generated DTO classes, the schema is the contract.",
            inputSchema = schema(
                required = listOf("action", "kind"),
                "action" to string("OCPP action name, e.g. RequestBatterySwap or BatterySwap"),
                "kind" to kindProperty(),
            ),
        ) { request ->
            CallToolResult(listOf(TextContent(tools.getSchema(request.string("action"), request.string("kind")))))
        }

        server.addTool(
            name = "validate_payload",
            description = "Validate one OCPP 2.1 payload against its official schema. Returns valid=true, or every " +
                "violation with its JSON path, keyword and message, plus the RPC error code a peer would answer with.",
            inputSchema = schema(
                required = listOf("action", "kind", "payload"),
                "action" to string("OCPP action name, e.g. RequestBatterySwap"),
                "kind" to kindProperty(),
                "payload" to buildJsonObject {
                    put("type", "object")
                    put("description", "The payload object (the 4th element of a CALL, the 3rd of a CALLRESULT)")
                },
            ),
        ) { request ->
            tools.reply(tools.validatePayload(request.string("action"), request.string("kind"), request.json("payload")))
        }

        server.addTool(
            name = "decode_frame",
            description = "Decode one OCPP-J frame as sent over the WebSocket, e.g. [2,\"19223201\",\"BootNotification\",{...}], " +
                "and validate its payload. A CALLRESULT carries no action, so pass call_action to validate it.",
            inputSchema = schema(
                required = listOf("frame"),
                "frame" to string("The frame text exactly as it went over the wire"),
                "call_action" to string("For a CALLRESULT: the action of the CALL it answers"),
            ),
        ) { request ->
            tools.reply(tools.decodeFrame(request.string("frame"), request.optionalString("call_action")))
        }

        server.addTool(
            name = "run_swap",
            description = "Point swapve's station simulator at a running CSMS and run one battery swap scenario end " +
                "to end: S01 (station starts the swap), S02 (waits for the CSMS to send RequestBatterySwap — trigger " +
                "it while this runs), or F6 (drop the connection mid-swap, reconnect and resend BatteryIn with the same " +
                "messageId). Every frame received is checked against the official schemas. Returns passed, the reason " +
                "if not, and a one-line-per-CALL summary of the exchange. The raw frames are included when the run " +
                "fails, or always with include_frames.",
            inputSchema = schema(
                required = listOf("csms_url", "scenario"),
                "csms_url" to string("WebSocket endpoint without the station id, e.g. ws://localhost:8080/ocpp"),
                "scenario" to buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray { StationScenario.entries.forEach { add(JsonPrimitive(it.name)) } })
                },
                "station_id" to string("Station identity appended to the URL. Default CS001"),
                "password" to string("Basic auth password, if the CSMS requires one. The user name is the station id"),
                "include_frames" to buildJsonObject {
                    put("type", "boolean")
                    put("description", "Return every raw frame even when the run passes. Default false: a passing run is tens of KB")
                },
                "timeout_seconds" to buildJsonObject {
                    put("type", "integer")
                    put("description", "Give up after this many seconds. Default 120")
                },
            ),
        ) { request ->
            val scenario = request.string("scenario").let { name ->
                StationScenario.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                    ?: throw IllegalArgumentException("scenario must be S01, S02 or F6 — got $name")
            }
            val timeout = (request.arguments?.get("timeout_seconds") as? JsonPrimitive)?.intOrNull ?: 120
            tools.reply(
                tools.runSwap(
                    csmsUrl = request.string("csms_url"),
                    scenario = scenario,
                    stationId = request.optionalString("station_id"),
                    password = request.optionalString("password"),
                    timeout = timeout.seconds,
                    includeFrames = (request.arguments?.get("include_frames") as? JsonPrimitive)?.booleanOrNull ?: false,
                ),
            )
        }

        return server
    }

    private fun SwapveTools.reply(node: JsonNode) = CallToolResult(listOf(TextContent(render(node))))

    private fun CallToolRequest.optionalString(name: String): String? =
        (arguments?.get(name) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun CallToolRequest.string(name: String): String =
        optionalString(name) ?: throw IllegalArgumentException("missing argument: $name")

    /** 객체로 오든 문자열로 오든 JSON 텍스트로 돌려준다 — 클라이언트마다 보내는 모양이 다르다. */
    private fun CallToolRequest.json(name: String): String {
        val value = arguments?.get(name) ?: throw IllegalArgumentException("missing argument: $name")
        return if (value is JsonPrimitive && value.isString) value.content else value.toString()
    }

    private fun schema(required: List<String>, vararg properties: Pair<String, JsonObject>) = ToolSchema(
        properties = buildJsonObject { properties.forEach { (name, spec) -> put(name, spec) } },
        required = required,
    )

    private fun string(description: String) = buildJsonObject {
        put("type", "string")
        put("description", description)
    }

    private fun kindProperty() = buildJsonObject {
        put("type", "string")
        put("enum", buildJsonArray { listOf("request", "response", "send").forEach { add(JsonPrimitive(it)) } })
        put("description", "request = the CALL payload, response = the CALLRESULT payload, send = a SEND payload")
    }

    private fun version(): String = SwapveMcpServer::class.java.`package`?.implementationVersion ?: "dev"
}
