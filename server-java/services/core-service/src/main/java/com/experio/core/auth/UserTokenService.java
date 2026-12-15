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

        String rawToken = SecureTokens.generate();
        userTokenRepository.save(new UserToken(user, purpose, SecureTokens.sha256Hex(rawToken), now.plus(timeToLive)));
        return rawToken;
    }

    /**
     * Validates a raw token, marks it as used and returns its owner.
     */
    @Transactional
    public User consume(String rawToken, TokenPurpose purpose) {
        Instant now = clock.instant();

        UserToken token = userTokenRepository.findByTokenHashAndPurpose(SecureTokens.sha256Hex(rawToken), purpose)
                .filter(candidate -> candidate.isUsable(now))
                .orElseThrow(InvalidTokenException::new);

        token.markUsed(now);
        return token.getUser();
    }



}
