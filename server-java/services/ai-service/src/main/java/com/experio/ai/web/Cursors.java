package com.experio.ai.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.function.Function;

/**
 * Opaque pagination cursors: Base64 of the sort key. Opaque, so clients cannot build or depend on them,
 * and the sort key can change later without breaking anyone.
 */
public final class Cursors {

    private Cursors() {
    }

    public static String encode(String position) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(position.getBytes(StandardCharsets.UTF_8));
    }

    /** @return null for "no cursor" (first page); 400 INVALID_CURSOR for anything unreadable */
    public static <T> T decode(String cursor, int parts, Function<String[], T> parser) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            String[] values = new String(Base64.getUrlDecoder().decode(cursor.trim()), StandardCharsets.UTF_8)
                    .split("\\|", -1);
            if (values.length != parts) {
                throw new IllegalArgumentException("Expected " + parts + " parts");
            }
            return parser.apply(values);
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw new InvalidCursorException();
        }
    }

    public static class InvalidCursorException extends ErrorResponseException {

        InvalidCursorException() {
            super(HttpStatus.BAD_REQUEST, problem(), null);
        }

        private static ProblemDetail problem() {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "The pagination cursor is invalid.");
            problem.setTitle("Invalid cursor");
            problem.setProperty("code", "INVALID_CURSOR");
            return problem;
        }
    }
}
