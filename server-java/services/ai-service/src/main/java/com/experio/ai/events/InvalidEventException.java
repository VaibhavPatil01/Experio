package com.experio.ai.events;

/**
 * The event can never be processed, however often it is retried (a required field is missing, an id
 * is malformed, ...). The error handler sends it straight to the dead-letter topic.
 */
public class InvalidEventException extends RuntimeException {

    public InvalidEventException(String message) {
        super(message);
    }
}
