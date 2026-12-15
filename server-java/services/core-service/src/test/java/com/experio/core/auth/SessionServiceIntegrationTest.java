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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SessionServiceIntegrationTest {

    @Autowired
    private SessionService sessionService;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private UserRepository userRepository;

    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    void refresh_returnsNewAccessAndRefreshTokens() {
        IssuedRefreshToken first = refreshTokenService.startSession(newUser());

        AuthSession session = sessionService.refresh(first.rawValue());

        assertThat(session.accessToken().value()).isNotBlank();
        assertThat(session.refreshToken().rawValue()).isNotEqualTo(first.rawValue());
    }

    @Test
    void refresh_withReplayedToken_killsTheSession_throughTheOuterTransaction() {
        IssuedRefreshToken first = refreshTokenService.startSession(newUser());
        IssuedRefreshToken second = sessionService.refresh(first.rawValue()).refreshToken();

        assertThatThrownBy(() -> sessionService.refresh(first.rawValue()))
                .isInstanceOf(InvalidRefreshTokenException.class);
        assertThatThrownBy(() -> sessionService.refresh(second.rawValue()))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    void logout_endsTheSession() {
        IssuedRefreshToken token = refreshTokenService.startSession(newUser());

        sessionService.logout(token.rawValue());

        assertThatThrownBy(() -> sessionService.refresh(token.rawValue()))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    void refresh_rejectsMissingCookie() {
        assertThatThrownBy(() -> sessionService.refresh(null))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    private User newUser() {
        return userRepository.saveAndFlush(new User("session-" + UUID.randomUUID() + "@example.com", "Session User"));
    }
}
