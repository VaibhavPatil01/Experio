package com.experio.core.auth;

import com.experio.core.user.User;
import com.experio.core.user.UserService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class LoginService {

    private final UserService userService;
    private final PasswordEncoder passwordEncoder;
    private final AccessTokenService accessTokenService;
    private final String dummyPasswordHash;
    private final RefreshTokenService refreshTokenService;

    public LoginService(UserService userService,
                        PasswordEncoder passwordEncoder,
                        AccessTokenService accessTokenService,
                        RefreshTokenService refreshTokenService) {
        this.userService = userService;
        this.passwordEncoder = passwordEncoder;
        this.accessTokenService = accessTokenService;
        this.refreshTokenService = refreshTokenService;
        this.dummyPasswordHash = passwordEncoder.encode("timing-attack-protection-dummy-password");
    }

    @Transactional
    public AuthSession login(String email, String rawPassword) {
        Optional<User> candidate = userService.findByEmail(email);
        String storedHash = candidate.map(User::getPasswordHash).orElse(null);

        // Always run exactly one BCrypt check, so the response time does not reveal
        // whether the email exists or the account has a password.
        boolean passwordMatches = passwordEncoder.matches(
                rawPassword, storedHash != null ? storedHash : dummyPasswordHash);

        if (storedHash == null || !passwordMatches) {
            throw new InvalidCredentialsException();
        }

        User user = candidate.get();
        if (!user.isEmailVerified()) {
            throw new EmailNotVerifiedException();
        }

        return new AuthSession(accessTokenService.issue(user), refreshTokenService.startSession(user));
    }
}
