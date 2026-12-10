package dev.swapve.mcp

import dev.swapve.ocpp.rpc.DecodeOutcome
import dev.swapve.ocpp.rpc.MessageType
import dev.swapve.ocpp.rpc.OcppFrame
import dev.swapve.ocpp.rpc.OcppFrameCodec
import dev.swapve.ocpp.schema.OcppPayloadValidator
import dev.swapve.ocpp.schema.PayloadValidation
import dev.swapve.ocpp.session.MessageDirection
import dev.swapve.ocpp.session.OcppEventRecord
import dev.swapve.station.CallFailed
import dev.swapve.station.SimulatedFault
import dev.swapve.station.StationScenario
import dev.swapve.station.StationScenarios
import dev.swapve.station.StationSimulator
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ObjectNode
import kotlin.time.Duration

/**
 * MCP 도구 다섯의 실제 동작. 프로토콜은 모르고, 입력을 받아 JSON 을 돌려준다.
 *
 * [SwapveMcpServer] 가 이것을 MCP 도구로 감싼다. 둘을 나눈 이유는 시험이다 — 도구의 판정은
 * stdio 를 세우지 않고 함수 호출로 확인할 수 있어야 한다.
 *
 * 입력이 틀렸을 때(없는 action, JSON 이 아닌 페이로드)는 [IllegalArgumentException] 을 던진다.
 * 서버가 그것을 도구 오류(`isError`)로 바꾼다. 페이로드가 스키마를 어긴 것은 오류가 아니라
 * 이 도구가 내놓는 정상적인 답이다.
 */
class SwapveTools(
    private val validator: OcppPayloadValidator = OcppPayloadValidator(),
    private val codec: OcppFrameCodec = OcppFrameCodec(),
    private val mapper: ObjectMapper = ObjectMapper(),
) {

    /**
     * `ocpp-core` jar 에 실린 공식 스키마 181개. 그 목록과 읽는 함수(`OcppSchemas`)는 배포 라이브러리의
     * internal 이라, 공개 API 를 넓히지 않고 같은 리소스를 직접 읽는다.
     */
    private val schemaNames: Set<String> by lazy { resource("_index.txt").lines().filter(String::isNotBlank).toSet() }

    /** 스키마가 있는 action 전부. CALL 로 오가는 것과 2.1 의 SEND 로만 오가는 것을 나눠 준다. */
    fun listActions(): ObjectNode {
        val names = schemaNames
        val calls = names.filter { it.endsWith(REQUEST) }.map { it.removeSuffix(REQUEST) }.sorted()
        val sends = names.filterNot { it.endsWith(REQUEST) || it.endsWith(RESPONSE) }.sorted()
        return mapper.createObjectNode().apply {
            put("schemaVersion", resource("_version.txt").trim())
            putArray("callActions").apply { calls.forEach { add(it) } }
            putArray("sendActions").apply { sends.forEach { add(it) } }
        }
    }

    /** 공식 스키마 원문. [kind] 는 `request` · `response` · `send` 다. */
    fun getSchema(action: String, kind: String): String {
        val name = schemaName(action, kind)
        require(name in schemaNames) { "no official schema named $name — list_actions shows what exists" }
        return resource("$name.json")
    }

    /** 페이로드 하나를 공식 스키마로 검사한다. 어긴 곳마다 경로 · 키워드 · 설명을 돌려준다. */
    fun validatePayload(action: String, kind: String, payloadJson: String): ObjectNode {
        val name = schemaName(action, kind)
        require(name in schemaNames) { "no official schema named $name — list_actions shows what exists" }
        val payload = readJson(payloadJson, "payload")
        return verdict(validator.validateAgainst(name, payload))
    }

    /**
     * OCPP-J 프레임 한 줄을 풀고, 페이로드까지 검사한다.
     *
     * CALLRESULT 에는 action 이 실려 있지 않다 — 어느 CALL 에 대한 응답인지 [callAction] 으로 알려
     * 줘야 검사할 수 있다(Part 4 §4.1.6). 없으면 풀기만 하고 그 사실을 적는다.
     */
    fun decodeFrame(frame: String, callAction: String?): ObjectNode {
        val result = mapper.createObjectNode()
        when (val outcome = codec.decode(frame)) {
            is DecodeOutcome.Malformed -> {
                result.put("decoded", false)
                result.put("messageId", outcome.messageId)
                result.put("errorCode", outcome.errorCode.name)
                result.put("errorDescription", outcome.errorDescription)
            }
            is DecodeOutcome.Ignored -> {
                result.put("decoded", false)
                result.put("note", "message type ${outcome.messageTypeNumber} is not one this codec answers; a peer ignores it")
            }
            is DecodeOutcome.Decoded -> {
                val decoded = outcome.frame
                result.put("decoded", true)
                result.put("type", decoded.type.name)
                result.put("messageId", decoded.messageId)
                describe(decoded, result)
                if (decoded is OcppFrame.CallResult && callAction == null) {
                    result.put("note", "a CALLRESULT carries no action — pass call_action to validate its payload")
                } else {
                    result.set("validation", verdict(validator.validate(decoded, callAction)))
                }
            }
        }
        return result
    }

    /**
     * 스테이션 시뮬레이터를 [csmsUrl] 에 붙여 [scenario] 를 끝까지 돌린다.
     *
     * 상대 탓의 실패도 결과다 — 던지지 않고 `passed: false` 와 사유로 돌려준다.
     *
     * 오간 프레임 원문은 실패했을 때와 [includeFrames] 일 때만 싣는다. 무엇이 틀렸는지는 대개 거기에
     * 있지만, 통과한 교환 한 번의 원문은 수만 자라 AI 도구의 맥락을 그만큼 차지한다 — 실제 클라이언트로
     * 써 보고 나서 정한 기본값이다. 대신 누가 어떤 CALL 을 보냈는지는 늘 `exchange` 로 요약한다.
     */
    suspend fun runSwap(
        csmsUrl: String,
        scenario: StationScenario,
        stationId: String?,
        password: String?,
        timeout: Duration,
        includeFrames: Boolean = false,
    ): ObjectNode {
        val options = buildMap {
            put("csms-url", csmsUrl)
            stationId?.let { put("station-id", it) }
            password?.let { put("password", it) }
        }
        val config = StationScenarios.standardConfig(options)
        val log = mutableListOf<String>()
        val result = mapper.createObjectNode()
        result.put("scenario", scenario.name)
        result.put("connectUrl", config.connectUrl)

        StationSimulator(config, faults = StationScenarios.faultsFor(scenario)).use { simulator ->
            try {
                val requestId = withTimeout(timeout) { StationScenarios.run(simulator, scenario, log = { log += it }) }
                result.put("passed", true)
                result.put("requestId", requestId)
            } catch (timedOut: TimeoutCancellationException) {
                val waitingFor = if (scenario == StationScenario.S02) " (S02 waits for your CSMS to send RequestBatterySwap)" else ""
                failed(result, "no result within $timeout$waitingFor")
            } catch (fault: SimulatedFault) {
                failed(result, "simulated fault: ${fault.message}")
            } catch (rejected: CallFailed) {
                failed(result, "the CSMS side failed: ${rejected.message}")
            } catch (verdict: IllegalStateException) {
                failed(result, "scenario check failed: ${verdict.message}")
            } catch (unreachable: Exception) {
                // 접속 실패는 java.net 의 예외로 온다. 그 사실이 곧 결과라 이름과 함께 돌려준다.
                failed(result, "could not talk to the CSMS: ${describeCause(unreachable)}")
            }
            result.putArray("unsupportedActions").apply { simulator.unsupportedActions.forEach { add(it) } }
            result.putArray("log").apply { log.forEach { add(it) } }
            result.put("frameCount", simulator.eventLog.size())
            val records = simulator.eventLog.all()
            result.putArray("exchange").apply { records.mapNotNull(::summarize).forEach { add(it) } }
            if (includeFrames || !result["passed"].asBoolean()) result.putArray("frames").apply {
                records.forEach { record ->
                    addObject().apply {
                        put("seq", record.seq)
                        put("direction", record.direction.name)
                        record.action?.let { put("action", it) }
                        put("messageId", record.messageId)
                        set("frame", parseOrText(record.payload))
                    }
                }
            }
        }
        return result
    }

    /**
     * 프레임 하나를 한 줄로 — CALL 과 오류만 남긴다. 성공한 CALLRESULT 는 앞의 CALL 에 딸린 것이라
     * 따로 적으면 줄 수만 두 배가 된다.
     */
    private fun summarize(record: OcppEventRecord): String? {
        val frame = parseOrText(record.payload)
        val from = if (record.direction == MessageDirection.OUTBOUND) "station → CSMS" else "CSMS → station"
        return when (frame[0]?.asInt()) {
            MessageType.CALL.number, MessageType.SEND.number -> "$from: ${record.action ?: frame[2]?.asString()}"
            MessageType.CALL_ERROR.number, MessageType.CALL_RESULT_ERROR.number -> "$from: ${frame[2]?.asString()} answering ${record.action ?: record.messageId}"
            else -> null
        }
    }

    fun render(node: JsonNode): String = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(node)

    private fun schemaName(action: String, kind: String): String = when (kind) {
        "request" -> action + REQUEST
        "response" -> action + RESPONSE
        "send" -> action
        else -> throw IllegalArgumentException("kind must be request, response or send — got $kind")
    }

    private fun verdict(validation: PayloadValidation): ObjectNode = mapper.createObjectNode().apply {
        when (validation) {
            PayloadValidation.Valid -> put("valid", true)
            PayloadValidation.NotApplicable -> put("note", "no schema applies to this frame type")
            is PayloadValidation.Invalid -> {
                put("valid", false)
                put("schema", validation.schemaName)
                put("errorCode", validation.errorCode.name)
                put("errorDescription", validation.errorDescription)
                putArray("violations").apply {
                    validation.violations.forEach { violation ->
                        addObject().apply {
                            put("instancePath", violation.instancePath)
                            put("keyword", violation.keyword)
                            put("message", violation.message)
                        }
                    }
                }
            }
        }
    }

    private fun describe(frame: OcppFrame, into: ObjectNode) {
        when (frame) {
            is OcppFrame.Call -> { into.put("action", frame.action); into.set("payload", frame.payload) }
            is OcppFrame.Send -> { into.put("action", frame.action); into.set("payload", frame.payload) }
            is OcppFrame.CallResult -> into.set("payload", frame.payload)
            is OcppFrame.CallError -> describeError(frame.errorCode, frame.errorDescription, frame.errorDetails, into)
            is OcppFrame.CallResultError -> describeError(frame.errorCode, frame.errorDescription, frame.errorDetails, into)
        }
    }

    private fun describeError(code: String, description: String, details: ObjectNode, into: ObjectNode) {
        into.put("errorCode", code)
        into.put("errorDescription", description)
        into.set("errorDetails", details)
    }

    /** 핸드셰이크 거절처럼 메시지 없이 오는 예외가 있어, 원인 사슬에서 처음 나오는 설명까지 붙인다. */
    private fun describeCause(error: Throwable): String =
        generateSequence(error) { it.cause }.take(5)
            .joinToString(" <- ") { listOfNotNull(it::class.java.simpleName, it.message).joinToString(": ") }

    private fun failed(result: ObjectNode, reason: String) {
        result.put("passed", false)
        result.put("reason", reason)
    }

    private fun readJson(text: String, what: String): JsonNode = try {
        mapper.readTree(text)
    } catch (invalid: JacksonException) {
        throw IllegalArgumentException("$what is not JSON: ${invalid.originalMessage}")
    }

    private fun parseOrText(text: String): JsonNode = try {
        mapper.readTree(text)
    } catch (notJson: JacksonException) {
        mapper.nodeFactory.stringNode(text)
    }

    private fun resource(name: String): String =
        (SwapveTools::class.java.classLoader.getResourceAsStream("$SCHEMA_ROOT/$name")
            ?: error("$SCHEMA_ROOT/$name is not on the classpath — is ocpp-core missing?"))
            .use { it.readBytes().decodeToString() }

    private companion object {
        const val SCHEMA_ROOT = "dev/swapve/ocpp/schemas"

        const val REQUEST = "Request"
        const val RESPONSE = "Response"
    }
}
