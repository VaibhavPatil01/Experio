package com.experio.core.comment;

import com.experio.core.common.error.ApiException;
import com.experio.core.common.error.ErrorCode;

import java.util.UUID;

/** Business errors of the comment feature, grouped because each is a one-liner. */
final class CommentExceptions {

    private CommentExceptions() {
    }

    static class CommentNotFoundException extends ApiException {
        CommentNotFoundException(UUID commentId) {
            super(ErrorCode.COMMENT_NOT_FOUND, "Comment not found or deleted: " + commentId);
        }
    }

    static class CommentForbiddenException extends ApiException {
        CommentForbiddenException(UUID commentId, UUID userId) {
            super(ErrorCode.COMMENT_FORBIDDEN, "User " + userId + " may not change comment " + commentId);
        }
    }

    static class InvalidParentCommentException extends ApiException {
        InvalidParentCommentException(UUID parentId, UUID postId) {
            super(ErrorCode.INVALID_PARENT_COMMENT, "Comment " + parentId + " is not on post " + postId);
        }
    }
}
