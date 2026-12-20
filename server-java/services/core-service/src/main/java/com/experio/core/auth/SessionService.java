package com.experio.core.auth;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SessionService {

    private final RefreshTokenService refreshTokenService;
    private final AccessTokenService accessTokenService;

    public SessionService(RefreshTokenService refreshTokenService, AccessTokenService accessTokenService) {
        this.refreshTokenService = refreshTokenService;
        this.accessTokenService = accessTokenService;
    }

    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public AuthSession refresh(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new InvalidRefreshTokenException();
        }
        RotatedSession rotated = refreshTokenService.rotate(rawRefreshToken);
        return new AuthSession(accessTokenService.issue(rotated.user()), rotated.refreshToken());
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            refreshTokenService.endSession(rawRefreshToken);
        }
    }
}
