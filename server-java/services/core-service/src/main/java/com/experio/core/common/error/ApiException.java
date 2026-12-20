package com.experio.core.common.error;

/**
 * Base class for business exceptions that map to a client-facing error.
 * <p>
 * The exception message is for logs and may contain internal details;
 * clients only ever see the generic title and detail of the {@link ErrorCode}.
 */
public abstract class ApiException extends RuntimeException {

    private final ErrorCode errorCode;

    protected ApiException(ErrorCode errorCode, String internalMessage) {
        super(internalMessage);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
