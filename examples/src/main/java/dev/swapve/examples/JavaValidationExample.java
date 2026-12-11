package dev.swapve.examples;

import dev.swapve.ocpp.rpc.RpcErrorCode;
import dev.swapve.ocpp.schema.OcppPayloadValidator;
import dev.swapve.ocpp.schema.PayloadValidation;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * "Is this payload valid OCPP 2.1?" from Java, with no session.
 *
 * <p>{@link OcppPayloadValidator} checks a payload against the 181 official schemas and returns a
 * value; it never throws for a bad payload. Build it once and share it: the constructor compiles
 * every schema, and the instance is safe to use from many threads.
 */
public final class JavaValidationExample {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final OcppPayloadValidator VALIDATOR = new OcppPayloadValidator();

    public static void main(String[] args) {
        // 1. A valid BootNotification CALL. Valid is a Kotlin `data object`: in Java, Valid.INSTANCE.
        PayloadValidation valid = VALIDATOR.validateCall("BootNotification",
                json("{\"reason\":\"PowerUp\",\"chargingStation\":{\"model\":\"M1\",\"vendorName\":\"ACME\"}}"));
        expect(valid == PayloadValidation.Valid.INSTANCE, "expected Valid, got " + valid);
        System.out.println("BootNotification -> Valid");

        // 2. The same without the required chargingStation. Invalid carries the RPC error code you
        //    would answer with, and every violation behind it.
        PayloadValidation missing = VALIDATOR.validateCall("BootNotification", json("{\"reason\":\"PowerUp\"}"));
        expect(missing instanceof PayloadValidation.Invalid, "expected Invalid, got " + missing);
        PayloadValidation.Invalid invalid = (PayloadValidation.Invalid) missing;
        expect(invalid.getErrorCode() == RpcErrorCode.OccurrenceConstraintViolation,
                "expected OccurrenceConstraintViolation, got " + invalid.getErrorCode());
        System.out.println("BootNotification without chargingStation -> " + invalid.getErrorCode()
                + " " + invalid.getViolations());

        // 3. An action with no schema is a violation too (NotImplemented), not an exception.
        PayloadValidation unknown = VALIDATOR.validateCall("NoSuchAction", json("{}"));
        expect(unknown instanceof PayloadValidation.Invalid
                        && ((PayloadValidation.Invalid) unknown).getErrorCode() == RpcErrorCode.NotImplemented,
                "expected Invalid(NotImplemented), got " + unknown);
        System.out.println("NoSuchAction -> NotImplemented");

        System.out.println("JavaValidationExample OK");
    }

    private static JsonNode json(String text) {
        return MAPPER.readTree(text);
    }

    private static void expect(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}
