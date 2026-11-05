package com.experio.core.auth;

import com.experio.core.user.User;
import com.experio.core.user.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegistrationService {

    private final UserService userService;
    private final EmailVerificationService emailVerificationService;

    public RegistrationService(UserService userService, EmailVerificationService emailVerificationService) {
        this.userService = userService;
        this.emailVerificationService = emailVerificationService;
    }

    @Transactional
    public User register(String email, String displayName, String rawPassword) {
        User user = userService.register(email, displayName, rawPassword);
        emailVerificationService.startVerification(user);
        return user;
    }
}
