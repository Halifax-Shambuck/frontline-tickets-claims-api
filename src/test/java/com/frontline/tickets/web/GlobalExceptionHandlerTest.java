package com.frontline.tickets.web;

import com.frontline.tickets.exception.ErrorCode;
import com.frontline.tickets.exception.IdempotencyInFlightException;
import com.frontline.tickets.exception.IdempotencyKeyReusedException;
import com.frontline.tickets.exception.NotFoundException;
import com.frontline.tickets.exception.SoldOutException;
import com.frontline.tickets.web.GlobalExceptionHandler.ApiError;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void soldOutIs409WithItsOwnCode() {
        ResponseEntity<ApiError> response = handler.soldOut(new SoldOutException(3L, 5));

        assertError(response, 409, ErrorCode.SOLD_OUT,
                "Ticket type 3 is sold out (capacity 5)");
    }

    @Test
    void inFlightIs409WithADifferentCodeThanSoldOut() {
        ResponseEntity<ApiError> response =
                handler.inFlight(new IdempotencyInFlightException(3L));

        assertError(response, 409, ErrorCode.IDEMPOTENCY_KEY_IN_FLIGHT,
                "A claim with this Idempotency-Key for ticket type 3 is still being processed;"
                        + " retry with the same key shortly");
    }

    @Test
    void reusedKeyIs422() {
        ResponseEntity<ApiError> response =
                handler.keyReused(new IdempotencyKeyReusedException(3L));

        assertError(response, 422, ErrorCode.IDEMPOTENCY_KEY_REUSED,
                "This Idempotency-Key was already used for a different claim on ticket type 3;"
                        + " use a new key for a new claim");
    }

    @Test
    void notFoundKeepsItsExistingShapeAndGainsACode() {
        ResponseEntity<ApiError> response =
                handler.notFound(new NotFoundException("Event 99 not found"));

        assertError(response, 404, ErrorCode.NOT_FOUND, "Event 99 not found");
    }

    @ParameterizedTest
    @CsvSource({
            "NOT_FOUND, 404",
            "VALIDATION_FAILED, 400",
            "SOLD_OUT, 409",
            "IDEMPOTENCY_KEY_IN_FLIGHT, 409",
            "IDEMPOTENCY_KEY_REUSED, 422"})
    void everyCodeMapsToItsStatus(ErrorCode code, int expectedStatus) {
        assertEquals(expectedStatus, code.status().value());
    }

    private static void assertError(ResponseEntity<ApiError> response, int status,
                                    ErrorCode code, String message) {
        ApiError body = response.getBody();
        assertAll(
                () -> assertEquals(status, response.getStatusCode().value()),
                () -> assertEquals(status, body.status()),
                () -> assertEquals(code, body.code()),
                () -> assertEquals(message, body.message()),
                () -> assertTrue(body.fields().isEmpty()));
    }
}
