package com.experio.core.auth;

import java.time.Instant;

public record TokenResponse(String accessToken, String tokenType, Instant expiresAt) {

    static TokenResponse bearer(AccessToken token) {
        return new TokenResponse(token.value(), "Bearer", token.expiresAt());
    }

    @Override
    public String toString() {
        return "TokenResponse[accessToken=***, tokenType=" + tokenType + ", expiresAt=" + expiresAt + "]";
    }
}
