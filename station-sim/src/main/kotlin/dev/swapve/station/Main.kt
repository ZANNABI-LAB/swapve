package dev.swapve.station

import kotlinx.coroutines.runBlocking
import kotlin.system.exitProcess

/**
 * 실행 진입점 — 붙어서 교환 1건을 완주하고 끝난다.
 *
 * ```
 * ./gradlew :station-sim:run --args="--csms-url ws://localhost:8080/ocpp --station-id CS001 --swap-order Out-In"
 * ```
 *
 * 인자는 전부 선택이고 기본값은 `TC_S_103_CSMS` 의 모양을 따른다 — **배터리 2개 세트**,
 * 입고 슬롯과 출고 슬롯이 서로 다르다.
 */
object StationSimCli {

    internal val USAGE = """
        station-sim — an OCPP 2.1 battery swap station simulator

          --csms-url <url>          CSMS endpoint, without the station id. Default ws://localhost:8080/ocpp
          --station-id <id>         Station identifier. Default CS001
          --username <value>        Basic auth user name. Defaults to the station id
          --password <value>        Basic auth password. Omit it and no Authorization header is sent
          --slots <n>               Number of slots (= EVSEs). Default 4
          --set-size <n>            Batteries moved per exchange. Default 2
          --swap-order <In-Out|Out-In>  Exchange order. Default In-Out
          --id-token <value>        Authorization token for the swap. Default RFID-0001
          --id-token-type <type>    Token type. Default ISO14443
          --charging-id-token <v>   Separate token for the charging transactions
                                    (BatterySwapCtrlr.IdToken). Omit it and they are reported
                                    as unauthorized transactions
          --request-id <n>          Correlation number for the swap. Default 1001.
                                    With --remote-start the CSMS value overwrites it (S02.FR.02)
          --remote-start            ★ S02 — do not start on our own; wait for the CSMS to send
                                    a RequestBatterySwapRequest. This is the standard use case,
                                    an app asking for the swap:
                                      POST /api/swaps {"stationId": ..., "idToken": ...}
          --fault-f6                ★ F6 — reproduce a connection lost just before the battery
                                    goes out. Run as far as BatteryIn, drop, reconnect, and
                                    resend BatteryIn **under the same messageId**. A CSMS with
                                    an idempotency ledger replays its stored response and its
                                    books do not grow.
    """.trimIndent()

    @JvmStatic
    fun main(args: Array<String>) {
        if (args.any { it == "--help" || it == "-h" }) {
            println(USAGE)
            return
        }

        val remoteStart = args.any { it == REMOTE_START_FLAG }
        val faultF6 = args.any { it == FAULT_F6_FLAG }

        // `require` 와 `error` 를 그대로 새어 나가게 두면 오타 하나에 스택트레이스가 뜬다.
        // 종료 코드는 다른 실패와 같은 1 이다 — 이 프로그램의 실패는 한 종류다.
        val config = try {
            require(!(remoteStart && faultF6)) {
                "$REMOTE_START_FLAG and $FAULT_F6_FLAG cannot be used together — F6 is a station-initiated path"
            }
            StationScenarios.standardConfig(parse(args.filterNot { it == REMOTE_START_FLAG || it == FAULT_F6_FLAG }.toTypedArray()))
        } catch (invalid: IllegalArgumentException) {
            System.err.println(invalid.message)
            exitProcess(1)
        } catch (invalid: IllegalStateException) {
            System.err.println(invalid.message)
            exitProcess(1)
        }

        println("station-sim → ${config.connectUrl} (order ${config.swapOrder.wireValue}, ${config.insertSlots.size} batteries)")

        val scenario = when {
            remoteStart -> StationScenario.S02
            faultF6 -> StationScenario.F6
            else -> StationScenario.S01
        }

        // 상대와의 사이에서 난 실패는 스택트레이스가 답이 아니다. 무응답도 끊긴 연결도
        // 이 도구가 알아내려고 온 결과이지 버그가 아니라서, 한 줄로 말하고 1 로 끝낸다.
        // 시나리오 판정([runF6] 의 check)이나 인자 오류는 여기서 잡지 않는다 — 그건 우리
        // 쪽이 틀렸다는 뜻이라 트레이스가 그대로 필요하다.
        try {
            runScenario(config, scenario)
        } catch (fault: SimulatedFault) {
            System.err.println("station-sim stopped: ${fault.message}")
            exitProcess(1)
        } catch (failed: CallFailed) {
            System.err.println("station-sim stopped: ${failed.message}")
            exitProcess(1)
        }
    }

    /** 시나리오 하나를 끝까지 돌린다. 경로 자체는 [StationScenarios] 에 있고, 여기는 출력만 맡는다. */
    private fun runScenario(config: StationSimConfig, scenario: StationScenario) {
        StationSimulator(config, faults = StationScenarios.faultsFor(scenario)).use { simulator ->
            val requestId = runBlocking {
                StationScenarios.run(simulator, scenario, log = ::println) {
                    println("  curl -X POST localhost:8080/api/swaps -H 'Content-Type: application/json' \\")
                    println("       -d '{\"stationId\":\"${config.stationId}\",\"idToken\":" +
                        "{\"idToken\":\"${config.idToken.idToken}\",\"type\":\"${config.idToken.type}\"}}'")
                }
            }
            val label = if (scenario == StationScenario.F6) "F6 complete" else "Exchange complete"
            println("$label: requestId=$requestId, ${simulator.eventLog.size()} messages exchanged")
        }
    }

    /** S02 원격 개시 대기 모드. 값을 받지 않는 인자라 [parse] 에 넣지 않는다. */
    private const val REMOTE_START_FLAG = "--remote-start"

    /** F6 재접속 재전송. 값을 받지 않는 인자라 [parse] 에 넣지 않는다. */
    private const val FAULT_F6_FLAG = "--fault-f6"

    /**
     * 값을 받는 옵션 전부. **모르는 이름은 조용히 무시하지 않는다** — `--slot 6` 은 오타지만
     * 파서에게는 `--` 로 시작하는 정상적인 짝이라, 예전에는 아무 말 없이 기본 4 슬롯으로
     * 떴다. 준 값이 무시된 것을 준 사람이 알 길이 없었다. 값 없는 플래그
     * ([REMOTE_START_FLAG] · [FAULT_F6_FLAG])는 여기 오기 전에 걸러진다.
     */
    internal val KNOWN = setOf(
        "csms-url", "station-id", "username", "password", "slots", "set-size",
        "swap-order", "id-token", "id-token-type", "charging-id-token", "request-id",
    )

    /** `--key value` 짝만 읽는다. 외부 파서 라이브러리를 쓰지 않는다 — 의존성 0 이 원칙이다. */
    internal fun parse(args: Array<String>): Map<String, String> {
        val options = LinkedHashMap<String, String>()
        var index = 0
        while (index < args.size) {
            val token = args[index]
            require(token.startsWith("--")) { "unknown argument: $token\n\n$USAGE" }
            require(index + 1 < args.size) { "argument without a value: $token\n\n$USAGE" }
            val key = token.removePrefix("--")
            require(key in KNOWN) {
                "unknown option: $token (known: ${KNOWN.joinToString { "--$it" }}, " +
                    "$REMOTE_START_FLAG, $FAULT_F6_FLAG)\n\n$USAGE"
            }
            options[key] = args[index + 1]
            index += 2
        }
        return options
    }

}
