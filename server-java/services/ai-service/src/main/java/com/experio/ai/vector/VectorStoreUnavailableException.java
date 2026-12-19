package com.experio.ai.vector;

/** Qdrant could not be reached or answered with an error. Transient: worth retrying later. */
public class VectorStoreUnavailableException extends RuntimeException {

    public VectorStoreUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
