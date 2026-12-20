package com.experio.core.user;

import com.experio.core.common.error.ApiException;
import com.experio.core.common.error.ErrorCode;

public class EmailAlreadyRegisteredException extends ApiException {

    public EmailAlreadyRegisteredException(String email) {
        super(ErrorCode.EMAIL_ALREADY_REGISTERED, "Email is already registered: " + email);
    }
}
