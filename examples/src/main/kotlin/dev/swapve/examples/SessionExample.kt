package dev.swapve.examples

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import dev.swapve.ocpp.rpc.RpcErrorCode
import dev.swapve.ocpp.session.InMemoryOcppEventLog
import dev.swapve.ocpp.session.InboundResponse
import dev.swapve.ocpp.session.OcppCall
import dev.swapve.ocpp.session.OcppResult
import dev.swapve.ocpp.session.OcppSessions
import dev.swapve.ocpp.session.TransmitOutcome
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.Instant

/**
 * A CSMS and a station, each with an `ocpp-core` session, talking over an in-memory pipe.
 *
 * In a real system the pipe is a WebSocket. Everything else is what you would write:
 * a `transmit` function, a handler for incoming CALLs, and `receive` fed in arrival order.
 */
private val mapper = ObjectMapper()

private fun json(text: String) = mapper.readTree(text) as ObjectNode

fun main() = runBlocking {
    val toCsms = Channel<String>(Channel.UNLIMITED)
    val toStation = Channel<String>(Channel.UNLIMITED)

    // One OcppSessions per side, held for the life of the process. The event sink is required:
    // the OCPP log is what derived state is rebuilt from. Implement OcppEventSink to persist it.
    val csmsSide = OcppSessions(Clock.systemUTC(), eventSink = InMemoryOcppEventLog())
    val stationSide = OcppSessions(Clock.systemUTC(), eventSink = InMemoryOcppEventLog())

    // The CSMS answers BootNotification. Payloads are JsonNode — there are no generated DTOs;
    // the official schema decides what is valid, and the session checks it on both directions.
    val csms = csmsSide.open(
        stationId = "CS001",
        transmit = { line -> toStation.send(line); TransmitOutcome.Delivered },
        onCall = { _, call ->
            when (call.action) {
                "BootNotification" -> InboundResponse.Respond(
                    json("""{"currentTime":"${Instant.now()}","interval":300,"status":"Accepted"}"""),
                )
                else -> InboundResponse.Fail(RpcErrorCode.NotImplemented, "no handler for ${call.action}")
            }
        },
    )
    val station = stationSide.open(
        stationId = "CS001",
        transmit = { line -> toCsms.send(line); TransmitOutcome.Delivered },
        onCall = { _, _ -> InboundResponse.Fail(RpcErrorCode.NotImplemented, "station handles nothing here") },
    )

    // Reading the socket stays yours: feed every line to receive(), in the order it arrived.
    val pumps = listOf(
        launch { for (line in toCsms) csms.receive(line) },
        launch { for (line in toStation) station.receive(line) },
    )

    // 1. A valid CALL. Every outcome is a value — nothing here throws.
    val boot = station.call(
        OcppCall("BootNotification", json("""{"reason":"PowerUp","chargingStation":{"model":"M1","vendorName":"ACME"}}""")),
    )
    check(boot is OcppResult.Accepted) { "expected Accepted, got $boot" }
    println("BootNotification -> ${boot.payload.get("status").asText()}")

    // 2. An invalid CALL — `chargingStation` is required. The CSMS session rejects it against the
    // official schema before your handler runs, and the station gets a CALLERROR back.
    val bad = station.call(OcppCall("BootNotification", json("""{"reason":"PowerUp"}""")))
    check(bad is OcppResult.Rejected) { "expected Rejected, got $bad" }
    check(bad.knownErrorCode == RpcErrorCode.OccurrenceConstraintViolation) { "got ${bad.errorCode}" }
    println("invalid BootNotification -> ${bad.errorCode}: ${bad.errorDescription}")

    csms.close()
    station.close()
    toCsms.close()
    toStation.close()
    pumps.forEach { it.join() }
    println("SessionExample OK")
}
