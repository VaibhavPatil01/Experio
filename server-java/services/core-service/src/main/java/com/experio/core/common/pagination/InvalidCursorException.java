package com.experio.core.common.pagination;

import com.experio.core.common.error.ApiException;
import com.experio.core.common.error.ErrorCode;

public class InvalidCursorException extends ApiException {

    public InvalidCursorException(String internalMessage) {
        super(ErrorCode.INVALID_CURSOR, internalMessage);
    }
}
