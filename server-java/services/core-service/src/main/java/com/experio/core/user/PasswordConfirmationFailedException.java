package com.experio.core.user;

import com.experio.core.common.error.ApiException;
import com.experio.core.common.error.ErrorCode;

/** A dangerous action (account deletion) was confirmed with a wrong password. */
public class PasswordConfirmationFailedException extends ApiException {

    public PasswordConfirmationFailedException() {
        super(ErrorCode.PASSWORD_CONFIRMATION_FAILED, "Password confirmation failed");
    }
}
