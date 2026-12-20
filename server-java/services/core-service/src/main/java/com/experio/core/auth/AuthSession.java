package com.experio.core.auth;

public record AuthSession(AccessToken accessToken, IssuedRefreshToken refreshToken) {
}
