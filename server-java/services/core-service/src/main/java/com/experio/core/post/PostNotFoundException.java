package com.experio.core.post;

import com.experio.core.common.error.ApiException;
import com.experio.core.common.error.ErrorCode;

import java.util.UUID;

public class PostNotFoundException extends ApiException {

    public PostNotFoundException(UUID postId) {
        super(ErrorCode.POST_NOT_FOUND, "Post not found: " + postId);
    }
}
