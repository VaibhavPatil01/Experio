package com.experio.notification.realtime;

import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.socket.messaging.StompSubProtocolErrorHandler;

/**
 * Puts a stable, machine-readable code in the ERROR frame's {@code message} header, like the
 * {@code code} in our REST ProblemDetails. By default Spring sends the exception message, which here
 * would be a generic "Failed to send message to ExecutorSubscribableChannel[...]".
 * <p>
 * The frontend reacts to {@code UNAUTHORIZED} by refreshing the access token and reconnecting; any
 * other code is a bug and is not retried in a loop.
 */
class StompErrorHandler extends StompSubProtocolErrorHandler {

    static final String UNAUTHORIZED = "UNAUTHORIZED";
    static final String FORBIDDEN = "FORBIDDEN";
    static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    @Override
    protected Message<byte[]> handleInternal(StompHeaderAccessor errorHeaderAccessor, byte[] errorPayload,
                                             Throwable cause, StompHeaderAccessor clientHeaderAccessor) {
        if (cause != null) { // null: an ERROR coming from the broker, keep its message as is
            errorHeaderAccessor.setMessage(codeFor(cause));
        }
        return super.handleInternal(errorHeaderAccessor, errorPayload, cause, clientHeaderAccessor);
    }

    static String codeFor(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof AuthenticationException) {
                return UNAUTHORIZED;
            }
            if (current instanceof AccessDeniedException) {
                return FORBIDDEN;
            }
        }
        return INTERNAL_ERROR;
    }
}
