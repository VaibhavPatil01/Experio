package com.experio.core.auth;

import com.experio.core.profile.ProfileService;
import com.experio.core.user.User;
import com.experio.core.user.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The sign-up use case. It coordinates several modules in one transaction, which keeps those modules
 * independent of each other (user does not know about profile, profile does not know about auth).
 */
@Service
public class RegistrationService {

    private final UserService userService;
    private final ProfileService profileService;
    private final EmailVerificationService emailVerificationService;

    public RegistrationService(UserService userService, ProfileService profileService,
                               EmailVerificationService emailVerificationService) {
        this.userService = userService;
        this.profileService = profileService;
        this.emailVerificationService = emailVerificationService;
    }

    @Transactional
    public User register(String email, String displayName, String rawPassword) {
        User user = userService.register(email, displayName, rawPassword);
        profileService.createEmptyProfile(user);
        emailVerificationService.startVerification(user);
        return user;
    }
}
