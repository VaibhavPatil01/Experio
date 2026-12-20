package com.experio.core.auth;
import java.util.UUID;

public record VerificationEmailRequested(UUID userId, String email, String displayName, String rawToken) {
    @Override
    public String toString() {
        return "VerificationEmailRequested[userId=" + userId + ", rawToken=***]";
    }
}
