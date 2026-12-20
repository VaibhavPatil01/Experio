package com.experio.core.common.media;

import com.experio.core.common.error.ApiException;
import com.experio.core.common.error.ErrorCode;

/** 415 for a file type that is not accepted, 413 for a file that is too big. */
public class InvalidUploadException extends ApiException {

    private InvalidUploadException(ErrorCode code, String internalMessage) {
        super(code, internalMessage);
    }

    public static InvalidUploadException unsupportedType(String expected) {
        return new InvalidUploadException(ErrorCode.UNSUPPORTED_FILE_TYPE, "Expected " + expected);
    }

    public static InvalidUploadException tooLarge(long size, long max) {
        return new InvalidUploadException(ErrorCode.FILE_TOO_LARGE, size + " bytes, at most " + max);
    }
}
