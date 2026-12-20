package com.experio.core.auth.oauth;

/**
 * A sign-in that cannot complete. Never shown as an error page: the browser is sent back to the
 * frontend with {@code ?oauthError=<reason>}, a short machine-readable code it can explain.
 */
class OAuthLoginException extends RuntimeException {

    private final String reason;

    OAuthLoginException(String reason, String message) {
        super(message);
        this.reason = reason;
    }

    OAuthLoginException(String reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    String reason() {
        return reason;
    }
}
