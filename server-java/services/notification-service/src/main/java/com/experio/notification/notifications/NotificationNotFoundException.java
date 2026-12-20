package com.experio.notification.notifications;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * 404 both for "does not exist" and "belongs to someone else": a 403 would confirm that the id exists.
 * {@link ErrorResponseException} carries its own RFC 9457 body, which Spring MVC renders as is.
 */
class NotificationNotFoundException extends ErrorResponseException {

    NotificationNotFoundException() {
        super(HttpStatus.NOT_FOUND, problem(), null);
    }

    private static ProblemDetail problem() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Notification not found.");
        problem.setTitle("Notification not found");
        problem.setProperty("code", "NOTIFICATION_NOT_FOUND");
        return problem;
    }
}
