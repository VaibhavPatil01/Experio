package com.experio.core.auth;

import com.experio.core.user.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);

    private final RefreshTokenRepository refreshTokenRepository;
    private final AuthProperties authProperties;
    private final Clock clock;

    public RefreshTokenService(RefreshTokenRepository refreshTokenRepository,
                               AuthProperties authProperties,
                               Clock clock) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.authProperties = authProperties;
        this.clock = clock;
    }

    /** Called on login: starts a new session (token family). */
    @Transactional
    public IssuedRefreshToken startSession(User user) {
        return issue(user, UUID.randomUUID(), clock.instant()).issued();
    }

    /**
     * Exchanges a refresh token for a new one (rotation).
     * Presenting an already revoked token is treated as theft: the whole session family is revoked.
     */
    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public RotatedSession rotate(String rawToken) {
        Instant now = clock.instant();

        RefreshToken current = refreshTokenRepository.findByTokenHash(SecureTokens.sha256Hex(rawToken))
                .orElseThrow(InvalidRefreshTokenException::new);

        if (current.isRevoked()) {
            log.warn("Refresh token reuse detected for user {}; revoking session family {}",
                    current.getUser().getId(), current.getFamilyId());
            revokeFamily(current.getFamilyId(), now);
            throw new InvalidRefreshTokenException();
        }

        if (current.isExpired(now)) {
            throw new InvalidRefreshTokenException();
        }

        NewToken next = issue(current.getUser(), current.getFamilyId(), now);
        current.markReplacedBy(next.entity().getId(), now);

        return new RotatedSession(current.getUser(), next.issued());
    }

    /** Called on logout: revokes the whole session the token belongs to. Unknown tokens are ignored. */
    @Transactional
    public void endSession(String rawToken) {
        refreshTokenRepository.findByTokenHash(SecureTokens.sha256Hex(rawToken))
                .ifPresent(token -> revokeFamily(token.getFamilyId(), clock.instant()));
    }

    /** Logs the user out everywhere (after a password reset): every refresh token is revoked. */
    @Transactional
    public void endAllSessions(User user) {
        refreshTokenRepository.revokeAllOf(user, clock.instant());
    }

    private NewToken issue(User user, UUID familyId, Instant now) {
        String rawToken = SecureTokens.generate();
        RefreshToken entity = refreshTokenRepository.save(new RefreshToken(
                user, familyId, SecureTokens.sha256Hex(rawToken), now.plus(authProperties.refreshTokenTtl())));
        return new NewToken(entity, new IssuedRefreshToken(rawToken, entity.getExpiresAt()));
    }

    private void revokeFamily(UUID familyId, Instant now) {
        refreshTokenRepository.findByFamilyIdAndRevokedAtIsNull(familyId)
                .forEach(token -> token.revoke(now));
    }

    private record NewToken(RefreshToken entity, IssuedRefreshToken issued) {
    }
}
