package dev.swapve.examples

import dev.swapve.ocpp.rpc.RpcErrorCode
import dev.swapve.ocpp.session.InMemoryOcppEventLog
import dev.swapve.ocpp.session.InboundResponse
import dev.swapve.ocpp.session.MessageDirection
import dev.swapve.ocpp.session.OcppCall
import dev.swapve.ocpp.session.OcppEventRecord
import dev.swapve.ocpp.session.OcppEventSink
import dev.swapve.ocpp.session.OcppResult
import dev.swapve.ocpp.session.OcppSessions
import dev.swapve.ocpp.session.TransmitOutcome
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ObjectNode
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Clock
import java.time.Instant

/**
 * A durable [OcppEventSink]: every frame a session sends or receives becomes one JSON line in a file.
 *
 * `ocpp-core` ships only an in-memory log because persistence is your choice. This is the smallest
 * durable one — swap the file for a database table and the shape stays the same.
 */
class JsonLinesEventLog(private val file: Path) : OcppEventSink {

    private val mapper = ObjectMapper()
    private val lock = Any()
    private val lastSeq = HashMap<String, Long>()

    // Assigning seq and writing the line happen in one critical section, as in InMemoryOcppEventLog:
    // two threads must never write seq 3 before seq 2. A file that already has lines would need
    // lastSeq rebuilt from it on startup; this example always starts from an empty file.
    override fun append(
        stationId: String,
        direction: MessageDirection,
        action: String?,
        messageId: String,
        payload: String,
        occurredAt: Instant,
    ): OcppEventRecord = synchronized(lock) {
        val seq = (lastSeq[stationId] ?: 0L) + 1
        val record = OcppEventRecord(seq, stationId, direction, action, messageId, payload, occurredAt)
        val line = mapper.createObjectNode()
            .put("seq", seq)
            .put("stationId", stationId)
            .put("direction", direction.name)
            .put("action", action)
            .put("messageId", messageId)
            .put("payload", payload)
            .put("occurredAt", occurredAt.toString())
        Files.writeString(
            file,
            mapper.writeValueAsString(line) + "\n",
            StandardCharsets.UTF_8,
            StandardOpenOption.CREATE,
            StandardOpenOption.APPEND,
        )
        lastSeq[stationId] = seq
        record
    }

    /** Reads the file back. This is what a restart would rebuild derived state from. */
    fun readAll(): List<OcppEventRecord> = Files.readAllLines(file, StandardCharsets.UTF_8)
        .filter { it.isNotBlank() }
        .map { text ->
            val node = mapper.readTree(text)
            OcppEventRecord(
                seq = node.get("seq").asLong(),
                stationId = node.get("stationId").asString(),
                direction = MessageDirection.valueOf(node.get("direction").asString()),
                action = node.get("action").takeUnless { it.isNull }?.asString(),
                messageId = node.get("messageId").asString(),
                payload = node.get("payload").asString(),
                occurredAt = Instant.parse(node.get("occurredAt").asString()),
            )
        }
}

private val mapper = ObjectMapper()

private fun json(text: String) = mapper.readTree(text) as ObjectNode

fun main() = runBlocking {
    val file = Files.createTempFile("swapve-events", ".jsonl")
    val log = JsonLinesEventLog(file)

    // The same pipe as SessionExample; only the CSMS side writes to the file, the station keeps its log in memory.
    val toCsms = Channel<String>(Channel.UNLIMITED)
    val toStation = Channel<String>(Channel.UNLIMITED)
    val csms = OcppSessions(Clock.systemUTC(), eventSink = log).open(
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
    val station = OcppSessions(Clock.systemUTC(), eventSink = InMemoryOcppEventLog()).open(
        stationId = "CS001",
        transmit = { line -> toCsms.send(line); TransmitOutcome.Delivered },
        onCall = { _, _ -> InboundResponse.Fail(RpcErrorCode.NotImplemented, "station handles nothing here") },
    )
    val pumps = listOf(
        launch { for (line in toCsms) csms.receive(line) },
        launch { for (line in toStation) station.receive(line) },
    )

    val boot = station.call(
        OcppCall("BootNotification", json("""{"reason":"PowerUp","chargingStation":{"model":"M1","vendorName":"ACME"}}""")),
    )
    check(boot is OcppResult.Accepted) { "expected Accepted, got $boot" }

    csms.close()
    station.close()
    toCsms.close()
    toStation.close()
    pumps.forEach { it.join() }

    // The CSMS saw the CALL come in and its CALLRESULT go out: two lines, seq 1 then 2.
    val records = log.readAll()
    println("${records.size} records in $file")
    records.forEach { println("  #${it.seq} ${it.direction} ${it.action}: ${it.payload}") }
    check(records.size >= 2) { "expected the CALL and its CALLRESULT, got $records" }
    check(records.map { it.seq } == (1L..records.size).toList()) { "seq must be 1, 2, 3 …: $records" }
    check(records[0].direction == MessageDirection.INBOUND && records[0].action == "BootNotification")
    check(records[1].direction == MessageDirection.OUTBOUND && records[1].action == "BootNotification")

    Files.deleteIfExists(file)
    println("FileEventLogExample OK")
}
