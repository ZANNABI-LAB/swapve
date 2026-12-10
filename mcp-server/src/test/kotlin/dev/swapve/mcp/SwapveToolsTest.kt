package dev.swapve.mcp

import dev.swapve.station.StationScenario
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.net.ServerSocket
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class SwapveToolsTest {

    private val tools = SwapveTools()

    @Test
    fun `list_actions 는 Block S 의 CALL 과 2_1 의 SEND 를 나눠 보여 준다`() {
        val actions = tools.listActions()
        val calls = actions["callActions"].values().map { it.asString() }
        val sends = actions["sendActions"].values().map { it.asString() }

        assertTrue("BatterySwap" in calls && "RequestBatterySwap" in calls)
        assertTrue("NotifyPeriodicEventStream" in sends)
        assertTrue(actions["schemaVersion"].asString().startsWith("OCPP 2.1"))
    }

    @Test
    fun `get_schema 는 공식 스키마 원문을 돌려주고 없는 이름은 입력 오류다`() {
        assertTrue("\"\$id\"" in tools.getSchema("RequestBatterySwap", "request"))
        assertFailsWith<IllegalArgumentException> { tools.getSchema("Nope", "request") }
        assertFailsWith<IllegalArgumentException> { tools.getSchema("BatterySwap", "reply") }
    }

    @Test
    fun `validate_payload 는 어긴 곳을 경로와 함께 돌려준다`() {
        val missingType = tools.validatePayload(
            "RequestBatterySwap", "request", """{"requestId":1,"idToken":{"idToken":"RFID-1"}}""",
        )
        assertFalse(missingType["valid"].asBoolean())
        assertEquals("OccurrenceConstraintViolation", missingType["errorCode"].asString())
        assertEquals("required", missingType["violations"][0]["keyword"].asString())

        val complete = tools.validatePayload(
            "RequestBatterySwap", "request", """{"requestId":1,"idToken":{"idToken":"RFID-1","type":"ISO14443"}}""",
        )
        assertTrue(complete["valid"].asBoolean())

        assertFailsWith<IllegalArgumentException> { tools.validatePayload("BatterySwap", "request", "not json") }
    }

    @Test
    fun `decode_frame 은 CALLRESULT 를 어느 CALL 의 응답인지 알아야 검사한다`() {
        val frame = """[3,"19223201",{"currentTime":"2026-12-10T09:00:00Z","interval":300,"status":"Accepted"}]"""

        val unknown = tools.decodeFrame(frame, callAction = null)
        assertTrue(unknown["decoded"].asBoolean())
        assertFalse(unknown.has("validation"))

        val known = tools.decodeFrame(frame, callAction = "BootNotification")
        assertTrue(known["validation"]["valid"].asBoolean())
    }

    @Test
    fun `decode_frame 은 깨진 프레임을 상대가 돌려받을 오류 코드로 설명한다`() {
        val malformed = tools.decodeFrame("""[2,"1","BootNotification"]""", callAction = null)
        assertFalse(malformed["decoded"].asBoolean())
        assertTrue(malformed.has("errorCode"))
    }

    @Test
    fun `run_swap 은 닿지 않는 CSMS 를 던지지 않고 실패한 결과로 돌려준다`() = runBlocking {
        // 비어 있는 포트를 잡았다 놓아, 아무도 듣지 않는 주소를 만든다.
        val port = ServerSocket(0).use { it.localPort }
        val result = tools.runSwap("ws://localhost:$port/ocpp", StationScenario.S01, null, null, 10.seconds)

        assertFalse(result["passed"].asBoolean())
        assertTrue(result["reason"].asString().startsWith("could not talk to the CSMS"))
        assertEquals(0, result["frameCount"].asInt())
        // 실패한 실행은 프레임 원문을 싣는다 — 무엇이 틀렸는지는 대개 거기에 있다.
        assertTrue(result.has("frames"))
    }
}
