package com.experio.core.auth;

import com.experio.core.common.error.ApiException;
import com.experio.core.common.error.ErrorCode;

public class InvalidTokenException extends ApiException {

    public InvalidTokenException() {
        super(ErrorCode.INVALID_TOKEN, "Token is invalid, expired or already used");
    }
}
