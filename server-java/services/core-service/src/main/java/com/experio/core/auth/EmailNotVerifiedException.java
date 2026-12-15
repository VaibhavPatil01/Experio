package com.experio.core.auth;

import com.experio.core.common.error.ApiException;
import com.experio.core.common.error.ErrorCode;

public class EmailNotVerifiedException extends ApiException {

    public EmailNotVerifiedException() {
        super(ErrorCode.EMAIL_NOT_VERIFIED, "Email address is not verified");
    }
}
