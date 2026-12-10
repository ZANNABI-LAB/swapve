package dev.swapve.interop.monta

import com.monta.library.ocpp.common.session.OcppSession
import com.monta.library.ocpp.common.session.OcppSessionRepository
import com.monta.library.ocpp.common.transport.OcppCallException
import com.monta.library.ocpp.common.transport.OcppSettings
import com.monta.library.ocpp.v21.blocks.authorization.AuthorizationServerDispatcher
import com.monta.library.ocpp.v21.blocks.authorization.AuthorizeRequest
import com.monta.library.ocpp.v21.blocks.authorization.AuthorizeResponse
import com.monta.library.ocpp.v21.blocks.authorization.NotifySettlementRequest
import com.monta.library.ocpp.v21.blocks.authorization.NotifySettlementResponse
import com.monta.library.ocpp.v21.blocks.authorization.VatNumberValidationRequest
import com.monta.library.ocpp.v21.blocks.authorization.VatNumberValidationResponse
import com.monta.library.ocpp.v21.blocks.availability.AvailabilityServerDispatcher
import com.monta.library.ocpp.v21.blocks.availability.HeartbeatRequest
import com.monta.library.ocpp.v21.blocks.availability.HeartbeatResponse
import com.monta.library.ocpp.v21.blocks.availability.StatusNotificationRequest
import com.monta.library.ocpp.v21.blocks.availability.StatusNotificationResponse
import com.monta.library.ocpp.v21.blocks.batteryswapping.BatterySwapRequest
import com.monta.library.ocpp.v21.blocks.batteryswapping.BatterySwapResponse
import com.monta.library.ocpp.v21.blocks.batteryswapping.BatterySwappingServerDispatcher
import com.monta.library.ocpp.v21.blocks.batteryswapping.RequestBatterySwapRequest
import com.monta.library.ocpp.v21.blocks.batteryswapping.RequestBatterySwapResponse
import com.monta.library.ocpp.v21.blocks.diagnostics.ClosePeriodicEventStreamRequest
import com.monta.library.ocpp.v21.blocks.diagnostics.ClosePeriodicEventStreamResponse
import com.monta.library.ocpp.v21.blocks.diagnostics.DiagnosticsServerDispatcher
import com.monta.library.ocpp.v21.blocks.diagnostics.LogStatusNotificationRequest
import com.monta.library.ocpp.v21.blocks.diagnostics.LogStatusNotificationResponse
import com.monta.library.ocpp.v21.blocks.diagnostics.NotifyCustomerInformationRequest
import com.monta.library.ocpp.v21.blocks.diagnostics.NotifyCustomerInformationResponse
import com.monta.library.ocpp.v21.blocks.diagnostics.NotifyEventRequest
import com.monta.library.ocpp.v21.blocks.diagnostics.NotifyEventResponse
import com.monta.library.ocpp.v21.blocks.diagnostics.NotifyMonitoringReportRequest
import com.monta.library.ocpp.v21.blocks.diagnostics.NotifyMonitoringReportResponse
import com.monta.library.ocpp.v21.blocks.diagnostics.NotifyPeriodicEventStreamRequest
import com.monta.library.ocpp.v21.blocks.diagnostics.OpenPeriodicEventStreamRequest
import com.monta.library.ocpp.v21.blocks.diagnostics.OpenPeriodicEventStreamResponse
import com.monta.library.ocpp.v21.blocks.provisioning.BootNotificationRequest
import com.monta.library.ocpp.v21.blocks.provisioning.BootNotificationResponse
import com.monta.library.ocpp.v21.blocks.provisioning.NotifyReportRequest
import com.monta.library.ocpp.v21.blocks.provisioning.NotifyReportResponse
import com.monta.library.ocpp.v21.blocks.provisioning.ProvisioningServerDispatcher
import com.monta.library.ocpp.v21.blocks.provisioning.RegistrationStatusEnum
import com.monta.library.ocpp.v21.blocks.security.SecurityEventNotificationRequest
import com.monta.library.ocpp.v21.blocks.security.SecurityEventNotificationResponse
import com.monta.library.ocpp.v21.blocks.security.SecurityServerDispatcher
import com.monta.library.ocpp.v21.blocks.transactions.TransactionEventRequest
import com.monta.library.ocpp.v21.blocks.transactions.TransactionEventResponse
import com.monta.library.ocpp.v21.blocks.transactions.TransactionsServerDispatcher
import com.monta.library.ocpp.v21.common.AuthorizationStatusEnum
import com.monta.library.ocpp.v21.common.IdToken
import com.monta.library.ocpp.v21.common.IdTokenInfo
import com.monta.library.ocpp.v21.error.MessageErrorCodeV21
import com.monta.library.ocpp.v21.server.OcppServerV21Builder
import io.ktor.http.ContentType
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.concurrent.CopyOnWriteArrayList

/**
 * monta-app/library-ocpp(OCPP 2.1)로 만든 최소 CSMS — swapve 스테이션 시뮬레이터의 **바깥 심판**이다.
 *
 * monta 가 리스너에 넘긴 요청은 전부 [observed] 에 한 줄씩 쌓이고 `GET /observed` 가 그대로 돌려준다.
 * 판정은 "상대가 실제로 무엇을 처리했는가"로 한다 — 우리 쪽 로그가 아니다 (run.sh).
 *
 * ```
 * ./gradlew -p interop/monta run   # 저장소 루트에서 --args="--port 9100 [--remote-swap 7777]"
 * ```
 *
 * `--remote-swap <requestId>` 를 주면 스테이션이 부팅한 직후 `RequestBatterySwap`(S02)을 보낸다.
 */
private val observed = CopyOnWriteArrayList<String>()
private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

private fun record(identity: String, line: String) {
    observed += "$identity $line"
    println("[monta-csms] $identity $line")
}

// monta 는 시각을 `...ss.SSSX` 로 쓴다. `X` 는 정시 오프셋을 `+09` 로 써서 RFC 3339 를 어기고, UTC 만 `Z` 로
// 맞게 나온다. 그래서 이 CSMS 는 UTC 로만 시각을 건넨다 — docs/CONFORMANCE.md 에 적은 발견이다.
private fun utcNow(): ZonedDateTime = ZonedDateTime.now(ZoneOffset.UTC)

private fun unsupported(action: String): Nothing =
    throw OcppCallException(MessageErrorCodeV21.NotSupported, "$action is not handled by this test CSMS")

fun main(args: Array<String>) {
    val port = args.valueAfter("--port")?.toInt() ?: 9100
    val remoteSwapRequestId = args.valueAfter("--remote-swap")?.toLong()

    lateinit var sendRequestBatterySwap: suspend (String) -> Unit

    val server = OcppServerV21Builder()
        .onConnect { info -> record(info.identity, "connected") }
        .onDisconnect { info -> record(info.identity, "disconnected") }
        .localMode(OcppSessionRepository())
        .settings(OcppSettings())
        .addProvisioning(object : ProvisioningServerDispatcher.Listener {
            override suspend fun bootNotification(ocppSessionInfo: OcppSession.Info, request: BootNotificationRequest): BootNotificationResponse {
                record(ocppSessionInfo.identity, "BootNotification")
                if (remoteSwapRequestId != null) {
                    // 부팅 응답이 먼저 나가야 한다 — 방향마다 CALL 은 하나만 걸려 있을 수 있다.
                    scope.launch { delay(500); sendRequestBatterySwap(ocppSessionInfo.identity) }
                }
                return BootNotificationResponse(currentTime = utcNow(), interval = 300, status = RegistrationStatusEnum.Accepted)
            }

            override suspend fun notifyReport(ocppSessionInfo: OcppSession.Info, request: NotifyReportRequest): NotifyReportResponse {
                record(ocppSessionInfo.identity, "NotifyReport")
                return NotifyReportResponse()
            }
        })
        .addAvailability(object : AvailabilityServerDispatcher.Listener {
            override suspend fun heartbeat(ocppSessionInfo: OcppSession.Info, request: HeartbeatRequest): HeartbeatResponse {
                record(ocppSessionInfo.identity, "Heartbeat")
                return HeartbeatResponse(currentTime = utcNow())
            }

            override suspend fun statusNotification(ocppSessionInfo: OcppSession.Info, request: StatusNotificationRequest): StatusNotificationResponse {
                record(ocppSessionInfo.identity, "StatusNotification")
                return StatusNotificationResponse()
            }
        })
        .addAuthorization(object : AuthorizationServerDispatcher.Listener {
            override suspend fun authorize(ocppSessionInfo: OcppSession.Info, request: AuthorizeRequest): AuthorizeResponse {
                record(ocppSessionInfo.identity, "Authorize ${request.idToken.idToken}")
                return AuthorizeResponse(idTokenInfo = IdTokenInfo(status = AuthorizationStatusEnum.Accepted))
            }

            override suspend fun notifySettlement(ocppSessionInfo: OcppSession.Info, request: NotifySettlementRequest): NotifySettlementResponse =
                unsupported("NotifySettlement")

            override suspend fun vatNumberValidation(ocppSessionInfo: OcppSession.Info, request: VatNumberValidationRequest): VatNumberValidationResponse =
                unsupported("VatNumberValidation")
        })
        .addDiagnostics(object : DiagnosticsServerDispatcher.Listener {
            override suspend fun notifyEvent(ocppSessionInfo: OcppSession.Info, request: NotifyEventRequest): NotifyEventResponse {
                record(ocppSessionInfo.identity, "NotifyEvent")
                return NotifyEventResponse()
            }

            override suspend fun closePeriodicEventStream(ocppSessionInfo: OcppSession.Info, request: ClosePeriodicEventStreamRequest): ClosePeriodicEventStreamResponse =
                unsupported("ClosePeriodicEventStream")

            override suspend fun logStatusNotification(ocppSessionInfo: OcppSession.Info, request: LogStatusNotificationRequest): LogStatusNotificationResponse =
                unsupported("LogStatusNotification")

            override suspend fun notifyCustomerInformation(ocppSessionInfo: OcppSession.Info, request: NotifyCustomerInformationRequest): NotifyCustomerInformationResponse =
                unsupported("NotifyCustomerInformation")

            override suspend fun notifyMonitoringReport(ocppSessionInfo: OcppSession.Info, request: NotifyMonitoringReportRequest): NotifyMonitoringReportResponse =
                unsupported("NotifyMonitoringReport")

            override suspend fun notifyPeriodicEventStream(ocppSessionInfo: OcppSession.Info, request: NotifyPeriodicEventStreamRequest) =
                unsupported("NotifyPeriodicEventStream")

            override suspend fun openPeriodicEventStream(ocppSessionInfo: OcppSession.Info, request: OpenPeriodicEventStreamRequest): OpenPeriodicEventStreamResponse =
                unsupported("OpenPeriodicEventStream")
        })
        .addSecurity(object : SecurityServerDispatcher.Listener {
            override suspend fun securityEventNotification(ocppSessionInfo: OcppSession.Info, request: SecurityEventNotificationRequest): SecurityEventNotificationResponse {
                record(ocppSessionInfo.identity, "SecurityEventNotification ${request.type}")
                return SecurityEventNotificationResponse()
            }
        })
        .addTransactions(object : TransactionsServerDispatcher.Listener {
            override suspend fun transactionEvent(ocppSessionInfo: OcppSession.Info, request: TransactionEventRequest): TransactionEventResponse {
                record(ocppSessionInfo.identity, "TransactionEvent ${request.eventType}")
                return TransactionEventResponse()
            }
        })
        .addBatterySwapping(object : BatterySwappingServerDispatcher.Listener {
            override suspend fun batterySwap(ocppSessionInfo: OcppSession.Info, request: BatterySwapRequest): BatterySwapResponse {
                record(ocppSessionInfo.identity, "BatterySwap ${request.eventType} requestId=${request.requestId} batteries=${request.batteryData.size}")
                return BatterySwapResponse()
            }
        })
        .build()

    sendRequestBatterySwap = { identity ->
        val requestId = checkNotNull(remoteSwapRequestId)
        val response = server.sendMessage(
            identity,
            RequestBatterySwapRequest(idToken = IdToken(idToken = "RFID-0001", type = "ISO14443"), requestId = requestId),
        ) as RequestBatterySwapResponse
        record(identity, "RequestBatterySwap sent requestId=$requestId -> ${response.status}")
    }

    embeddedServer(Netty, port = port) {
        install(WebSockets)
        routing {
            get("/observed") {
                call.respondText(observed.joinToString("\n", postfix = "\n"), ContentType.Text.Plain)
            }
            webSocket("/ocpp/{identity}", protocol = "ocpp2.1") {
                val identity = call.parameters["identity"]!!
                server.connect(
                    identity = identity,
                    sendFrame = { println("[monta-csms] $identity -> $it"); send(Frame.Text(it)) },
                    closeConnection = { reason -> close(CloseReason(CloseReason.Codes.NORMAL, reason)) },
                )
                try {
                    for (frame in incoming) {
                        if (frame is Frame.Text) {
                            val text = frame.readText()
                            println("[monta-csms] $identity <- $text")
                            server.receiveMessage(identity, text)
                        }
                    }
                } finally {
                    server.disconnect(identity)
                }
            }
        }
    }.start(wait = true)
}

private fun Array<String>.valueAfter(flag: String): String? =
    indexOf(flag).takeIf { it >= 0 }?.let { getOrNull(it + 1) }
