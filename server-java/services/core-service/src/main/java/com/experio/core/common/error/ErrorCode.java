package com.experio.core.common.error;

import org.springframework.http.HttpStatus;

/**
 * Catalog of every client-facing error the service can return.
 * <p>
 * The enum name is sent to clients as the stable {@code code} field of the RFC 9457 problem response,
 * so frontends can branch on it without parsing human-readable text.
 */
public enum ErrorCode {

    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Bad Request", "Request validation failed."),
    EMAIL_ALREADY_REGISTERED(HttpStatus.CONFLICT, "Email already registered", "An account with this email already exists."),
    INVALID_TOKEN(HttpStatus.BAD_REQUEST, "Invalid or expired token", "The link is invalid, expired or has already been used."),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Invalid credentials", "Invalid email or password."),
    EMAIL_NOT_VERIFIED(HttpStatus.FORBIDDEN, "Email not verified", "Please verify your email address before logging in."),
    SESSION_EXPIRED(HttpStatus.UNAUTHORIZED, "Session expired", "Your session has expired. Please log in again."),
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "User not found", "User not found."),
    OAUTH_PROVIDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Sign-in provider not available", "This sign-in option is not available."),
    UNSUPPORTED_FILE_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported file type", "This file type is not accepted here."),
    FILE_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "File too large", "The file is larger than allowed."),
    MEDIA_STORAGE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "File storage unavailable", "Files cannot be uploaded right now. Please try again later."),
    // 403, not 401: the access token is valid, only the confirmation failed. A 401 would make the
    // frontend think the session expired and try to refresh it.
    PASSWORD_CONFIRMATION_FAILED(HttpStatus.FORBIDDEN, "Password confirmation failed",
            "The password is not correct."),
    AUTHENTICATION_REQUIRED(HttpStatus.UNAUTHORIZED, "Authentication required", "A valid access token is required to access this resource."),
    ACCESS_DENIED(HttpStatus.FORBIDDEN, "Access denied", "You do not have permission to access this resource."),
    POST_NOT_FOUND(HttpStatus.NOT_FOUND, "Post not found", "Post not found."),
    POST_FORBIDDEN(HttpStatus.FORBIDDEN, "Not allowed", "Only the author or an admin can change this post."),
    STALE_VERSION(HttpStatus.PRECONDITION_FAILED, "Version conflict",
            "This resource was changed by someone else. Reload it and try again."),
    PRECONDITION_REQUIRED(HttpStatus.PRECONDITION_REQUIRED, "Precondition required",
            "Send the current version in the If-Match header (use the ETag returned by GET)."),
    INVALID_CURSOR(HttpStatus.BAD_REQUEST, "Invalid cursor",
            "The pagination cursor is invalid or was created for a different sort order."),
    COMMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "Comment not found", "Comment not found."),
    COMMENT_FORBIDDEN(HttpStatus.FORBIDDEN, "Not allowed", "You are not allowed to change this comment."),
    INVALID_PARENT_COMMENT(HttpStatus.BAD_REQUEST, "Invalid parent comment",
            "The comment you are replying to does not belong to this post.");

    private final HttpStatus status;
    private final String title;
    private final String detail;

    ErrorCode(HttpStatus status, String title, String detail) {
        this.status = status;
        this.title = title;
        this.detail = detail;
    }

    public HttpStatus status() {
        return status;
    }

    public String title() {
        return title;
    }

    public String detail() {
        return detail;
    }
}
