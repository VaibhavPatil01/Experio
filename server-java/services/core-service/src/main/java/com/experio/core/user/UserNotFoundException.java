package com.experio.core.user;

import com.experio.core.common.error.ApiException;
import com.experio.core.common.error.ErrorCode;

import java.util.UUID;

public class UserNotFoundException extends ApiException {

    public UserNotFoundException(UUID userId) {
        super(ErrorCode.USER_NOT_FOUND, "User not found: " + userId);
    }
}
