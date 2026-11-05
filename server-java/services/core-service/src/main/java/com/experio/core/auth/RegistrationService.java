package com.experio.core.auth;

import com.experio.core.user.User;
import com.experio.core.user.UserService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegistrationService {

    private final UserService userService;
    private final UserTokenService userTokenService;
    private final ApplicationEventPublisher eventPublisher;
    private final AuthProperties authProperties;

    public RegistrationService(UserService userService,
                               UserTokenService userTokenService,
                               ApplicationEventPublisher eventPublisher,
                               AuthProperties authProperties) {
        this.userService = userService;
        this.userTokenService = userTokenService;
        this.eventPublisher = eventPublisher;
        this.authProperties = authProperties;
    }

    @Transactional
    public User register(String email, String displayName, String rawPassword) {
        User user = userService.register(email, displayName, rawPassword);

        String rawToken = userTokenService.issue(
                user, TokenPurpose.EMAIL_VERIFICATION, authProperties.emailVerificationTtl());

        eventPublisher.publishEvent(
                new VerificationEmailRequested(user.getId(), user.getEmail(), user.getDisplayName(), rawToken));

        return user;
    }
}
