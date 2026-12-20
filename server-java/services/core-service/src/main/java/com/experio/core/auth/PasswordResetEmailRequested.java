package com.experio.core.auth;

import java.util.UUID;

/** In-process event: send a password reset link (after the token is committed). */
public record PasswordResetEmailRequested(UUID userId, String email, String displayName, String rawToken) {
    @Override
    public String toString() {
        return "PasswordResetEmailRequested[userId=" + userId + ", rawToken=***]";
    }
}
