package com.experio.notification.events;

/**
 * The event itself is broken (missing header, missing required field). Retrying cannot help, so the
 * error handler sends it straight to the dead-letter topic.
 */
public class InvalidEventException extends RuntimeException {

    public InvalidEventException(String message) {
        super(message);
    }
}
