package dev.swapve.station

import dev.swapve.ocpp.session.MessageDirection
import dev.swapve.ocpp.swap.BatterySwapWire
import dev.swapve.swap.IdToken

/** 시뮬레이터가 상대 CSMS 에 거는 경로 셋. CLI 와 MCP 서버가 이 한 정의를 쓴다. */
enum class StationScenario {
    /** 스테이션이 교환을 시작한다 — 기본 경로다. */
    S01,

    /** CSMS 가 `RequestBatterySwap` 으로 시작한다. 상관 번호는 CSMS 가 발번한 값을 승계한다 (S02.FR.02). */
    S02,

    /** 출고 직전에 끊기고, 재접속해 같은 messageId 로 `BatteryIn` 을 되보낸다. */
    F6,
}

/**
 * 시나리오를 끝까지 돌리는 한 곳.
 *
 * CLI 만 쓰던 동안에는 `Main.kt` 안에 private 으로 있었다. MCP 서버가 같은 경로를 돌려야 하는데,
 * 옮겨 적으면 두 도구가 같은 이름으로 다른 시나리오를 돌게 된다. 그래서 여기로 꺼냈다.
 *
 * **진행 상황을 표준 출력에 직접 쓰지 않고 `log` 로 넘긴다.** MCP 의 stdio 전송에서는 표준 출력이
 * 프로토콜 통로라, 한 줄만 새어 나가도 상대 클라이언트가 그 줄을 메시지로 읽다가 끊는다.
 */
object StationScenarios {

    /** 시나리오가 요구하는 결함 주입. F6 만 출고 직전에 끊는다. */
    fun faultsFor(scenario: StationScenario): FaultInjection = when (scenario) {
        StationScenario.F6 -> FaultInjection.failingAt(SimStep.BATTERY_OUT, "the connection dropped mid-exchange")
        StationScenario.S01, StationScenario.S02 -> FaultInjection.None
    }

    /**
     * [simulator] 를 접속시키고 [scenario] 를 끝까지 돌린 뒤, 교환에 쓰인 `requestId` 를 돌려준다.
     *
     * 상대 탓의 실패(무응답 · 끊긴 연결 · 거절)는 [CallFailed] 나 [SimulatedFault] 로, 시나리오 판정
     * 실패는 [IllegalStateException] 으로 나간다 — 어느 쪽이 틀렸는지가 다르기 때문이다.
     *
     * @param onAwaitingRemoteStart S02 에서 부팅을 마치고 CSMS 의 요청을 기다리기 시작할 때 한 번 불린다.
     */
    suspend fun run(
        simulator: StationSimulator,
        scenario: StationScenario,
        log: (String) -> Unit = {},
        onAwaitingRemoteStart: () -> Unit = {},
    ): Int {
        simulator.connect()
        return when (scenario) {
            StationScenario.S01 -> {
                simulator.bootAndSwap()
                simulator.config.requestId
            }
            StationScenario.S02 -> {
                // 개시 주체가 CSMS(앱)다. 인가도 CSMS 가 이미 했으므로 여기서 Authorize 를 보내지 않는다.
                simulator.boot()
                log("Waiting for S02 — the CSMS has to send RequestBatterySwap.")
                onAwaitingRemoteStart()
                val requestId = simulator.awaitRemoteStart()
                simulator.runRemoteSwap()
                requestId
            }
            StationScenario.F6 -> {
                runF6(simulator, log)
                simulator.config.requestId
            }
        }
    }

    /**
     * F6 — 출고 직전에 끊기고, 재접속해 같은 messageId 로 되보낸다.
     *
     * 판정 대상은 **상대 CSMS** 다. 같은 `(stationId, messageId)` 로 두 번 온 `BatteryIn` 을
     * 멱등하게 처리하면 저장된 응답이 다시 오고 장부는 그대로여야 한다. 재전송에 대한 응답이
     * 오지 않으면 상대가 그 프레임을 조용히 버렸다는 뜻이고, 그것도 결과다.
     */
    private suspend fun runF6(simulator: StationSimulator, log: (String) -> Unit) {
        simulator.boot()

        try {
            simulator.runSwap()
            error("F6 ran without the fault firing — the drop should have happened just before BatteryOut")
        } catch (fault: SimulatedFault) {
            log("F6 fault fired: ${fault.message}")
        }

        val batteryIn = simulator.eventLog.of(simulator.config.stationId)
            .lastOrNull {
                it.direction == MessageDirection.OUTBOUND && it.action == BatterySwapWire.BATTERY_SWAP
            }
            ?: error("no BatteryIn went out — there is nothing to resend")
        log("F6 first BatteryIn: messageId=${batteryIn.messageId}, ${simulator.repliesTo(batteryIn.messageId)} replies")

        simulator.disconnect()
        simulator.reconnect()
        simulator.resendLastBatterySwap(sameMessageId = true)

        val replies = simulator.repliesTo(batteryIn.messageId)
        log("F6 after the resend: $replies replies to that same messageId")
        check(replies >= 2) {
            "no answer to the resend — the peer dropped it silently (messageId=${batteryIn.messageId})"
        }
    }

    /**
     * 기본 시나리오 구성. 키는 CLI 옵션 이름에서 `--` 를 뗀 것이다(`csms-url`, `slots` …).
     *
     * 앞의 `setSize` 개 슬롯은 비어 있고(투입 대상), 그다음 `setSize` 개 슬롯에는 내줄
     * 배터리가 들어 있다. 나머지 슬롯은 비워 둔다. **입고 슬롯과 출고 슬롯이 다르다**는
     * `TC_S_103_CSMS` 의 전제를 그대로 옮긴 것이다.
     */
    fun standardConfig(options: Map<String, String>): StationSimConfig {
        val slotCount = options.int("slots", 4)
        val setSize = options.int("set-size", 2)
        require(slotCount >= setSize * 2) {
            "not enough slots: $setSize to insert + $setSize to dispense = ${setSize * 2} needed, but there are $slotCount"
        }

        val insertSlots = (1..setSize).toList()
        val dispenseSlots = (setSize + 1..setSize * 2).toList()

        val slots = (1..slotCount).map { slotId ->
            SlotConfig(
                slotId = slotId,
                battery = if (slotId in dispenseSlots) {
                    SimBattery("BAT-FULL-$slotId", soC = 95.0, soH = 98.0)
                } else {
                    null
                },
            )
        }

        return StationSimConfig(
            csmsUrl = options["csms-url"] ?: "ws://localhost:8080/ocpp",
            stationId = options["station-id"] ?: "CS001",
            username = options["username"],
            password = options["password"],
            slots = slots,
            idToken = IdToken(
                options["id-token"] ?: "RFID-0001",
                options["id-token-type"] ?: "ISO14443",
            ),
            requestId = options.int("request-id", 1001),
            insertSlots = insertSlots,
            dispenseSlots = dispenseSlots,
            incomingBatteries = insertSlots.mapIndexed { index, slotId ->
                SimBattery("BAT-USED-$slotId", soC = 12.0 + index, soH = 90.0 - index)
            },
            swapOrder = swapOrderOf(options["swap-order"]),
            chargingIdToken = options["charging-id-token"],
        )
    }

    private fun swapOrderOf(value: String?): SwapOrder {
        if (value == null) return SwapOrder.IN_OUT
        return SwapOrder.entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) || it.name == value }
            ?: error("unknown swap order: $value (In-Out or Out-In)")
    }

    private fun Map<String, String>.int(key: String, fallback: Int): Int =
        this[key]?.let { it.toIntOrNull() ?: error("not a number: --$key $it") } ?: fallback
}
