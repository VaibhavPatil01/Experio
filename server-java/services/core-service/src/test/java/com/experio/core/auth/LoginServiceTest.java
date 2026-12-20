package com.experio.core.auth;

import com.experio.core.user.User;
import com.experio.core.user.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoginServiceTest {

    private static final String PASSWORD = "S3cret!pass";

    @Mock
    private UserService userService;

    @Mock
    private AccessTokenService accessTokenService;

    @Mock
    private RefreshTokenService refreshTokenService;

    private final PasswordEncoder passwordEncoder = spy(PasswordEncoderFactories.createDelegatingPasswordEncoder());

    private LoginService loginService;

    @BeforeEach
    void setUp() {
        loginService = new LoginService(userService, passwordEncoder, accessTokenService, refreshTokenService);
    }

    @Test
    void login_returnsSession_forVerifiedUserWithCorrectPassword() {
        User user = userWithPassword("ok@example.com", true);
        AccessToken accessToken = new AccessToken("jwt-value", Instant.parse("2026-12-15T10:15:00Z"));
        IssuedRefreshToken refreshToken = new IssuedRefreshToken("refresh-value", Instant.parse("2027-01-14T10:00:00Z"));
        when(userService.findByEmail("ok@example.com")).thenReturn(Optional.of(user));
        when(accessTokenService.issue(user)).thenReturn(accessToken);
        when(refreshTokenService.startSession(user)).thenReturn(refreshToken);

        AuthSession session = loginService.login("ok@example.com", PASSWORD);

        assertThat(session.accessToken()).isSameAs(accessToken);
        assertThat(session.refreshToken()).isSameAs(refreshToken);
    }


    @Test
    void login_rejectsWrongPassword() {
        User user = userWithPassword("ok@example.com", true);
        when(userService.findByEmail("ok@example.com")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> loginService.login("ok@example.com", "wrong-password"))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(accessTokenService, never()).issue(any());
        verify(refreshTokenService, never()).startSession(any());
    }


    @Test
    void login_rejectsUnknownEmail_butStillRunsAPasswordCheck() {
        when(userService.findByEmail("ghost@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> loginService.login("ghost@example.com", PASSWORD))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(passwordEncoder).matches(eq(PASSWORD), anyString());
    }

    @Test
    void login_rejectsOAuthOnlyAccountWithoutPassword() {
        User oauthUser = new User("oauth@example.com", "OAuth User");
        oauthUser.markEmailVerified(Instant.now());
        when(userService.findByEmail("oauth@example.com")).thenReturn(Optional.of(oauthUser));

        assertThatThrownBy(() -> loginService.login("oauth@example.com", PASSWORD))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(passwordEncoder).matches(eq(PASSWORD), anyString());
    }

    @Test
    void login_revealsUnverifiedStatus_onlyWhenPasswordIsCorrect() {
        User unverifiedUser = userWithPassword("new@example.com", false);
        when(userService.findByEmail("new@example.com")).thenReturn(Optional.of(unverifiedUser));

        assertThatThrownBy(() -> loginService.login("new@example.com", "wrong-password"))
                .isInstanceOf(InvalidCredentialsException.class);
        assertThatThrownBy(() -> loginService.login("new@example.com", PASSWORD))
                .isInstanceOf(EmailNotVerifiedException.class);
    }


    private User userWithPassword(String email, boolean verified) {
        User user = User.withPassword(email, "Test User", passwordEncoder.encode(PASSWORD));
        if (verified) {
            user.markEmailVerified(Instant.now());
        }
        return user;
    }
}
