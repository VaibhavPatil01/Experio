package com.experio.core.auth;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.user.User;
import com.experio.core.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RefreshTokenServiceIntegrationTest {

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private UserRepository userRepository;

    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    void rotate_issuesNewTokenForSameUser_valid30Days() {
        User user = newUser();
        IssuedRefreshToken first = refreshTokenService.startSession(user);

        RotatedSession rotated = refreshTokenService.rotate(first.rawValue());

        assertThat(rotated.user().getId()).isEqualTo(user.getId());
        assertThat(rotated.refreshToken().rawValue()).isNotEqualTo(first.rawValue());
        assertThat(rotated.refreshToken().expiresAt()).isAfter(Instant.now().plus(Duration.ofDays(29)));
    }

    @Test
    void reusingRotatedToken_revokesTheWholeSession() {
        User user = newUser();
        IssuedRefreshToken first = refreshTokenService.startSession(user);
        IssuedRefreshToken second = refreshTokenService.rotate(first.rawValue()).refreshToken();

        // Attacker replays the old token
        assertThatThrownBy(() -> refreshTokenService.rotate(first.rawValue()))
                .isInstanceOf(InvalidRefreshTokenException.class);

        // The legitimate latest token must now be dead too (revocation was committed, not rolled back)
        assertThatThrownBy(() -> refreshTokenService.rotate(second.rawValue()))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    void reuseInOneSession_doesNotAffectOtherSessions() {
        User user = newUser();
        IssuedRefreshToken laptop = refreshTokenService.startSession(user);
        IssuedRefreshToken phone = refreshTokenService.startSession(user);

        refreshTokenService.rotate(laptop.rawValue());
        assertThatThrownBy(() -> refreshTokenService.rotate(laptop.rawValue()))
                .isInstanceOf(InvalidRefreshTokenException.class);

        assertThat(refreshTokenService.rotate(phone.rawValue()).user().getId()).isEqualTo(user.getId());
    }

    @Test
    void endSession_makesTheTokenUnusable() {
        IssuedRefreshToken token = refreshTokenService.startSession(newUser());

        refreshTokenService.endSession(token.rawValue());

        assertThatThrownBy(() -> refreshTokenService.rotate(token.rawValue()))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    void rotate_rejectsUnknownToken() {
        assertThatThrownBy(() -> refreshTokenService.rotate("not-a-real-token"))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    private User newUser() {
        return userRepository.saveAndFlush(new User("refresh-" + UUID.randomUUID() + "@example.com", "Refresh User"));
    }
}
