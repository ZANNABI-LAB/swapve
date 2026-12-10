package dev.swapve.examples;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.swapve.ocpp.rpc.RpcErrorCode;
import dev.swapve.ocpp.session.InMemoryOcppEventLog;
import dev.swapve.ocpp.session.InboundResponse;
import dev.swapve.ocpp.session.OcppCall;
import dev.swapve.ocpp.session.OcppResult;
import dev.swapve.ocpp.session.OcppSessionAsync;
import dev.swapve.ocpp.session.OcppSessionsAsync;
import dev.swapve.ocpp.session.TransmitOutcome;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * The same CSMS-and-station exchange as {@code SessionExample.kt}, from Java.
 *
 * <p>Java goes through {@link OcppSessionsAsync}: an {@code Executor} in, {@code CompletableFuture}s
 * out, and no {@code kotlin.*} import anywhere. Kotlin properties are getters
 * ({@code result.getPayload()}), and a sealed interface is an ordinary interface that
 * {@code instanceof} patterns work on.
 */
public final class JavaSessionExample {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static void main(String[] args) throws Exception {
        ExecutorService executor = Executors.newCachedThreadPool();
        try (OcppSessionsAsync csmsSide = OcppSessionsAsync.using(executor, Clock.systemUTC(), new InMemoryOcppEventLog());
             OcppSessionsAsync stationSide = OcppSessionsAsync.using(executor, Clock.systemUTC(), new InMemoryOcppEventLog())) {

            // Each side's transmit hands the line to the other side's receive — a WebSocket in real life.
            // receive() keeps arrival order for you, so calling it from the transport thread is fine.
            OcppSessionAsync[] csms = new OcppSessionAsync[1];
            OcppSessionAsync[] station = new OcppSessionAsync[1];

            csms[0] = csmsSide.open(
                    "CS001",
                    line -> {
                        station[0].receive(line);
                        return CompletableFuture.completedFuture(TransmitOutcome.Delivered.INSTANCE);
                    },
                    (stationId, call) -> CompletableFuture.completedFuture(
                            "BootNotification".equals(call.getAction())
                                    ? new InboundResponse.Respond(json(
                                            "{\"currentTime\":\"" + Instant.now() + "\",\"interval\":300,\"status\":\"Accepted\"}"))
                                    : new InboundResponse.Fail(RpcErrorCode.NotImplemented, "no handler", MAPPER.createObjectNode())));

            station[0] = stationSide.open(
                    "CS001",
                    line -> {
                        csms[0].receive(line);
                        return CompletableFuture.completedFuture(TransmitOutcome.Delivered.INSTANCE);
                    },
                    (stationId, call) -> CompletableFuture.completedFuture(
                            new InboundResponse.Fail(RpcErrorCode.NotImplemented, "station handles nothing here", MAPPER.createObjectNode())));

            // 1. A valid CALL. The outcome is a value, never an exception.
            OcppResult boot = station[0].call(new OcppCall("BootNotification",
                    json("{\"reason\":\"PowerUp\",\"chargingStation\":{\"model\":\"M1\",\"vendorName\":\"ACME\"}}")))
                    .get(5, TimeUnit.SECONDS);
            if (!(boot instanceof OcppResult.Accepted accepted)) {
                throw new IllegalStateException("expected Accepted, got " + boot);
            }
            System.out.println("BootNotification -> " + accepted.getPayload().get("status").asText());

            // 2. An invalid CALL: the CSMS session rejects it against the official schema.
            OcppResult bad = station[0].call(new OcppCall("BootNotification", json("{\"reason\":\"PowerUp\"}")))
                    .get(5, TimeUnit.SECONDS);
            if (!(bad instanceof OcppResult.Rejected rejected)
                    || rejected.getKnownErrorCode() != RpcErrorCode.OccurrenceConstraintViolation) {
                throw new IllegalStateException("expected OccurrenceConstraintViolation, got " + bad);
            }
            System.out.println("invalid BootNotification -> " + rejected.getErrorCode() + ": " + rejected.getErrorDescription());
        } finally {
            executor.shutdownNow();
        }
        System.out.println("JavaSessionExample OK");
    }

    private static ObjectNode json(String text) {
        try {
            return (ObjectNode) MAPPER.readTree(text);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
