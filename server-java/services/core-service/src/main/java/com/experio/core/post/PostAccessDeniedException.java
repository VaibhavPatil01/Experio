package com.experio.core.post;

import com.experio.core.common.error.ApiException;
import com.experio.core.common.error.ErrorCode;

import java.util.UUID;

public class PostAccessDeniedException extends ApiException {

    public PostAccessDeniedException(UUID postId, UUID userId) {
        super(ErrorCode.POST_FORBIDDEN, "User " + userId + " may not change post " + postId);
    }
}
