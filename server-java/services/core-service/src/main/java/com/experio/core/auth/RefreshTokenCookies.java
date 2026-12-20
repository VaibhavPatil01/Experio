package com.experio.core.auth;

import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class RefreshTokenCookies {

    static final String NAME = "experio_refresh";
    static final String PATH = "/api/v1/auth";

    private final AuthProperties authProperties;

    RefreshTokenCookies(AuthProperties authProperties) {
        this.authProperties = authProperties;
    }

    public ResponseCookie issue(IssuedRefreshToken token) {
        return base(token.rawValue()).maxAge(authProperties.refreshTokenTtl()).build();
    }

    public ResponseCookie clear() {
        return base("").maxAge(Duration.ZERO).build();
    }

    private ResponseCookie.ResponseCookieBuilder base(String value) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(authProperties.refreshCookie().secure())
                .sameSite(authProperties.refreshCookie().sameSite())
                .path(PATH);
    }
}
