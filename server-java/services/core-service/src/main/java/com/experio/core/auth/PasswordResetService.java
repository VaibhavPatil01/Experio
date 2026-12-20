package com.experio.core.auth;

import com.experio.core.user.User;
import com.experio.core.user.UserService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * "Forgot password": a one-time link by email, then a new password.
 * <ul>
 *   <li>The request never says whether the email is registered (no account enumeration).</li>
 *   <li>The link is single-use, expires quickly, and only its SHA-256 hash is stored.</li>
 *   <li>A reset logs the user out everywhere: if the password leaked, so may have a session.</li>
 *   <li>Opening the emailed link proves the address, so the email counts as verified afterwards.
 *       It is also how a Google/GitHub-only user sets a first password.</li>
 * </ul>
 */
@Service
public class PasswordResetService {

    private final UserService userService;
    private final UserTokenService userTokenService;
    private final RefreshTokenService refreshTokenService;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;
    private final AuthProperties authProperties;
    private final Clock clock;

    public PasswordResetService(UserService userService, UserTokenService userTokenService,
                                RefreshTokenService refreshTokenService, PasswordEncoder passwordEncoder,
                                ApplicationEventPublisher eventPublisher, AuthProperties authProperties, Clock clock) {
        this.userService = userService;
        this.userTokenService = userTokenService;
        this.refreshTokenService = refreshTokenService;
        this.passwordEncoder = passwordEncoder;
        this.eventPublisher = eventPublisher;
        this.authProperties = authProperties;
        this.clock = clock;
    }

    /** Emails a reset link if the account exists; silently does nothing otherwise. */
    @Transactional
    public void requestReset(String email) {
        userService.findByEmail(email).ifPresent(user -> {
            // Issuing revokes any earlier unused link: only the newest one works
            String rawToken = userTokenService.issue(user, TokenPurpose.PASSWORD_RESET, authProperties.passwordResetTtl());
            eventPublisher.publishEvent(new PasswordResetEmailRequested(user.getId(), user.getEmail(), user.getDisplayName(), rawToken));
        });
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        User user = userTokenService.consume(rawToken, TokenPurpose.PASSWORD_RESET);
        user.changePassword(passwordEncoder.encode(newPassword));
        user.markEmailVerified(clock.instant());
        refreshTokenService.endAllSessions(user);
    }
}
