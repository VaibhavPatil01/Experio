package com.experio.core.auth;

import com.experio.core.common.error.ApiException;
import com.experio.core.common.error.ErrorCode;

public class InvalidRefreshTokenException extends ApiException {

    public InvalidRefreshTokenException() {
        super(ErrorCode.SESSION_EXPIRED, "Refresh token is invalid, expired or revoked");
    }
}
