package com.experio.core.auth;

import com.experio.core.user.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

@Service
public class UserTokenService {

    private static final int TOKEN_BYTES = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserTokenRepository userTokenRepository;
    private final Clock clock;

    public UserTokenService(UserTokenRepository userTokenRepository, Clock clock) {
        this.userTokenRepository = userTokenRepository;
        this.clock = clock;
    }

    /**
     * Creates a new one-time token and returns the RAW value (to be emailed).
     * Any previous unused token of the same purpose is revoked.
     */
    @Transactional
    public String issue(User user, TokenPurpose purpose, Duration timeToLive) {
        Instant now = clock.instant();

        userTokenRepository.findByUserAndPurposeAndUsedAtIsNull(user, purpose)
                .forEach(previous -> previous.markUsed(now));

        String rawToken = generateRawToken();
        userTokenRepository.save(new UserToken(user, purpose, hash(rawToken), now.plus(timeToLive)));
        return rawToken;
    }

    /**
     * Validates a raw token, marks it as used and returns its owner.
     */
    @Transactional
    public User consume(String rawToken, TokenPurpose purpose) {
        Instant now = clock.instant();

        UserToken token = userTokenRepository.findByTokenHashAndPurpose(hash(rawToken), purpose)
                .filter(candidate -> candidate.isUsable(now))
                .orElseThrow(InvalidTokenException::new);

        token.markUsed(now);
        return token.getUser();
    }

    private static String generateRawToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }
}
