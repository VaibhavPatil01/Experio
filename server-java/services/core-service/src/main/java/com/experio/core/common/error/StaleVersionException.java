package com.experio.core.common.error;

/** The client edited an old version of a resource (its If-Match no longer matches). Maps to 412. */
public class StaleVersionException extends ApiException {

    public StaleVersionException(String internalMessage) {
        super(ErrorCode.STALE_VERSION, internalMessage);
    }
}
