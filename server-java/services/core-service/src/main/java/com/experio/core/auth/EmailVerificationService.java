package com.experio.core.auth;

import com.experio.core.user.User;
import com.experio.core.user.UserService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

@Service
public class EmailVerificationService {

    private final UserService userService;
    private final UserTokenService userTokenService;
    private final ApplicationEventPublisher eventPublisher;
    private final AuthProperties authProperties;
    private final Clock clock;

    public EmailVerificationService(UserService userService,
                                    UserTokenService userTokenService,
                                    ApplicationEventPublisher eventPublisher,
                                    AuthProperties authProperties,
                                    Clock clock) {
        this.userService = userService;
        this.userTokenService = userTokenService;
        this.eventPublisher = eventPublisher;
        this.authProperties = authProperties;
        this.clock = clock;
    }

    /** Issues a fresh verification token and emails it (after commit). */
    @Transactional
    public void startVerification(User user) {
        String rawToken = userTokenService.issue(
                user, TokenPurpose.EMAIL_VERIFICATION, authProperties.emailVerificationTtl());

        eventPublisher.publishEvent(
                new VerificationEmailRequested(user.getId(), user.getEmail(), user.getDisplayName(), rawToken));
    }

    /** Consumes the token and marks the owner's email as verified. */
    @Transactional
    public void verify(String rawToken) {
        User user = userTokenService.consume(rawToken, TokenPurpose.EMAIL_VERIFICATION);
        user.markEmailVerified(clock.instant());
    }

    /**
     * Sends a new link if the account exists and is not verified yet.
     * Silently does nothing otherwise, so the API never reveals which emails are registered.
     */
    @Transactional
    public void resend(String email) {
        userService.findByEmail(email)
                .filter(user -> !user.isEmailVerified())
                .ifPresent(this::startVerification);
    }
}
