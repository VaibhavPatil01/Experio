package com.experio.core.auth;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import com.experio.core.config.SecurityConfig;
import com.experio.core.user.EmailAlreadyRegisteredException;
import com.experio.core.user.User;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import jakarta.servlet.http.Cookie;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpHeaders;
import static org.hamcrest.Matchers.containsString;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;

@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, RefreshTokenCookies.class})
@EnableConfigurationProperties(AuthProperties.class)
class AuthControllerTest {


    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RegistrationService registrationService;

    @MockitoBean
    private EmailVerificationService emailVerificationService;

    @MockitoBean
    private LoginService loginService;

    @MockitoBean private SessionService sessionService;
    @MockitoBean private PasswordResetService passwordResetService;

    @MockitoBean
    private JwtDecoder jwtDecoder;


    @Test
    void register_returns201_withUserBody_andNoSecrets() throws Exception {
        User user = User.withPassword("vaibhav@example.com", "Vaibhav", "{bcrypt}hash");
        when(registrationService.register("vaibhav@example.com", "Vaibhav", "S3cret!pass")).thenReturn(user);

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"email":"vaibhav@example.com","displayName":"Vaibhav","password":"S3cret!pass"}
								"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("vaibhav@example.com"))
                .andExpect(jsonPath("$.displayName").value("Vaibhav"))
                .andExpect(jsonPath("$.emailVerified").value(false))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    void register_returns400_withFieldErrors_whenInputIsInvalid() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"email":"not-an-email","displayName":"","password":"short"}
								"""))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.displayName").exists())
                .andExpect(jsonPath("$.errors.password").exists());

        verifyNoInteractions(registrationService);
    }

    @Test
    void register_returns409_whenEmailAlreadyRegistered() throws Exception {
        when(registrationService.register(any(), any(), any()))
                .thenThrow(new EmailAlreadyRegisteredException("taken@example.com"));

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"email":"taken@example.com","displayName":"X","password":"S3cret!pass"}
								"""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Email already registered"))
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"));
    }

    @Test
    void register_returns400_forUnsupportedApiVersion() throws Exception {
        mockMvc.perform(post("/api/v2/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"email":"a@example.com","displayName":"A","password":"S3cret!pass"}
								"""))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(registrationService);
    }

    @Test
    void verifyEmail_returns204_whenTokenIsValid() throws Exception {
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"token":"valid-token"}
								"""))
                .andExpect(status().isNoContent());

        verify(emailVerificationService).verify("valid-token");
    }

    @Test
    void verifyEmail_returns400_whenTokenIsInvalid() throws Exception {
        doThrow(new InvalidTokenException()).when(emailVerificationService).verify("bad-token");

        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"token":"bad-token"}
								"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid or expired token"));
    }

    @Test
    void resendVerification_returns202_evenForUnknownEmail() throws Exception {
        mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"email":"unknown@example.com"}
								"""))
                .andExpect(status().isAccepted());

        verify(emailVerificationService).resend("unknown@example.com");
    }

    @Test
    void login_returns200_withBearerToken_andNoStoreHeader() throws Exception {
        when(loginService.login("a@example.com", "S3cret!pass")).thenReturn(new AuthSession(
                new AccessToken("jwt-value", Instant.parse("2026-12-15T10:15:00Z")),
                new IssuedRefreshToken("refresh-value", Instant.parse("2027-01-14T10:00:00Z"))));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"email":"a@example.com","password":"S3cret!pass"}
								"""))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.accessToken").value("jwt-value"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-15T10:15:00Z"))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("experio_refresh=refresh-value")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("HttpOnly")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Secure")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("SameSite=Strict")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Path=/api/v1/auth")));

    }

    @Test
    void login_returns401_forInvalidCredentials() throws Exception {
        when(loginService.login(any(), any())).thenThrow(new InvalidCredentialsException());

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"email":"a@example.com","password":"wrong-pass"}
								"""))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title").value("Invalid credentials"));
    }

    @Test
    void login_returns403_whenEmailIsNotVerified() throws Exception {
        when(loginService.login(any(), any())).thenThrow(new EmailNotVerifiedException());

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"email":"a@example.com","password":"S3cret!pass"}
								"""))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Email not verified"));
    }


    @Test
    void refresh_returnsNewAccessToken_andRotatesCookie() throws Exception {
        when(sessionService.refresh("old-refresh")).thenReturn(new AuthSession(
                new AccessToken("new-jwt", Instant.parse("2026-12-15T10:30:00Z")),
                new IssuedRefreshToken("new-refresh", Instant.parse("2027-01-14T10:15:00Z"))));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .cookie(new Cookie(RefreshTokenCookies.NAME, "old-refresh")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("new-jwt"))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("experio_refresh=new-refresh")));
    }

    @Test
    void refresh_returns400_withoutCsrfHeader() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(new Cookie(RefreshTokenCookies.NAME, "old-refresh")))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(sessionService);
    }

    @Test
    void refresh_returns401_whenRefreshTokenIsInvalid() throws Exception {
        when(sessionService.refresh(any())).thenThrow(new InvalidRefreshTokenException());

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .cookie(new Cookie(RefreshTokenCookies.NAME, "stolen-or-expired")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title").value("Session expired"))
                .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
    }

    @Test
    void logout_returns204_andClearsCookie() throws Exception {
        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .cookie(new Cookie(RefreshTokenCookies.NAME, "current-refresh")))
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")));

        verify(sessionService).logout("current-refresh");
    }


}
