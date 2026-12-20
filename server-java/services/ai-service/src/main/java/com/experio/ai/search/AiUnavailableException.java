package com.experio.ai.search;

/** The embedding model (Gemini) failed or is rate-limiting us. Answered with 503: try again later. */
public class AiUnavailableException extends RuntimeException {

    public AiUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
