package com.experio.core.auth;

import com.experio.core.user.User;

public record RotatedSession(User user, IssuedRefreshToken refreshToken) {
}
