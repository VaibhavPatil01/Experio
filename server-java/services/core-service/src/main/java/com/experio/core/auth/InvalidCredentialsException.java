package com.experio.core.auth;

import com.experio.core.common.error.ApiException;
import com.experio.core.common.error.ErrorCode;

public class InvalidCredentialsException extends ApiException {

    public InvalidCredentialsException() {
        super(ErrorCode.INVALID_CREDENTIALS, "Invalid email or password");
    }
}
