package com.experio.notification.notifications;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.UUID;

/** Keyset position "after this notification": opaque Base64 of {@code createdAt|id}. */
record NotificationCursor(Instant createdAt, UUID id) {

    static NotificationCursor after(Notification notification) {
        return new NotificationCursor(notification.createdAt(), notification.id());
    }

    String encode() {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString((createdAt + "|" + id).getBytes(StandardCharsets.UTF_8));
    }

    static NotificationCursor decodeOrNull(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            String[] parts = new String(Base64.getUrlDecoder().decode(cursor.trim()), StandardCharsets.UTF_8).split("\\|", -1);
            if (parts.length != 2) {
                throw new IllegalArgumentException("Expected 2 parts");
            }
            return new NotificationCursor(Instant.parse(parts[0]), UUID.fromString(parts[1]));
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw new InvalidCursorException();
        }
    }

    static class InvalidCursorException extends ErrorResponseException {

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
