package com.experio.core.common.media;

import com.experio.core.common.error.ApiException;
import com.experio.core.common.error.ErrorCode;

public class MediaStorageUnavailableException extends ApiException {

    public MediaStorageUnavailableException(String internalMessage) {
        super(ErrorCode.MEDIA_STORAGE_UNAVAILABLE, internalMessage);
    }

    public MediaStorageUnavailableException(String internalMessage, Throwable cause) {
        this(internalMessage);
        initCause(cause);
    }
}
