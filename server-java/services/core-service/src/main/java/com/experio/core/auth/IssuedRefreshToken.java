package com.experio.core.auth;

import java.time.Instant;

public record IssuedRefreshToken(String rawValue, Instant expiresAt) {

    @Override
    public String toString() {
        return "IssuedRefreshToken[rawValue=***, expiresAt=" + expiresAt + "]";
    }
}
