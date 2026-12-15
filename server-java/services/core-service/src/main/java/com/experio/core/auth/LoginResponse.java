package com.experio.core.auth;

import java.time.Instant;

public record LoginResponse(String accessToken, String tokenType, Instant expiresAt) {

    static LoginResponse bearer(AccessToken token) {
        return new LoginResponse(token.value(), "Bearer", token.expiresAt());
    }

    @Override
    public String toString() {
        return "LoginResponse[accessToken=***, tokenType=" + tokenType + ", expiresAt=" + expiresAt + "]";
    }
}
