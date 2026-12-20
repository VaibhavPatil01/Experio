package com.experio.core.auth;

import com.experio.core.user.User;
import com.experio.core.user.UserResponse;

import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/{version}/auth")
public class AuthController {

    private static final String CSRF_HEADER = "X-Requested-With";
    private final RegistrationService registrationService;
    private final EmailVerificationService emailVerificationService;
    private final LoginService loginService;
    private final SessionService sessionService;
    private final PasswordResetService passwordResetService;
    private final RefreshTokenCookies refreshTokenCookies;
    public AuthController(RegistrationService registrationService,
                          EmailVerificationService emailVerificationService, LoginService loginService, SessionService sessionService,
                          PasswordResetService passwordResetService, RefreshTokenCookies refreshTokenCookies) {
        this.registrationService = registrationService;
        this.emailVerificationService = emailVerificationService;
        this.loginService = loginService;
        this.sessionService = sessionService;
        this.passwordResetService = passwordResetService;
        this.refreshTokenCookies = refreshTokenCookies;
    }

    /** 202 whether or not the email is registered: the response must not reveal accounts. */
    @PostMapping(path = "/forgot-password", version = "1")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        passwordResetService.requestReset(request.email());
    }

    @PostMapping(path = "/reset-password", version = "1")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        passwordResetService.resetPassword(request.token(), request.password());
    }

    @PostMapping(path = "/register", version = "1")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@Valid @RequestBody RegisterRequest request) {
        User user = registrationService.register(request.email(), request.displayName(), request.password());
        return UserResponse.from(user);
    }

    @PostMapping(path = "/verify-email", version = "1")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void verifyEmail(@Valid @RequestBody VerifyEmailRequest request) {
        emailVerificationService.verify(request.token());
    }

    @PostMapping(path = "/resend-verification", version = "1")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void resendVerification(@Valid @RequestBody ResendVerificationRequest request) {
        emailVerificationService.resend(request.email());
    }

    @PostMapping(path = "/login", version = "1")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        return sessionResponse(loginService.login(request.email(), request.password()));
    }

    @PostMapping(path = "/refresh", version = "1")
    public ResponseEntity<TokenResponse> refresh(
            @RequestHeader(CSRF_HEADER) String csrfHeader,
            @CookieValue(name = RefreshTokenCookies.NAME, required = false) String refreshToken) {
        return sessionResponse(sessionService.refresh(refreshToken));
    }

    @PostMapping(path = "/logout", version = "1")
    public ResponseEntity<Void> logout(
            @RequestHeader(CSRF_HEADER) String csrfHeader,
            @CookieValue(name = RefreshTokenCookies.NAME, required = false) String refreshToken) {
        sessionService.logout(refreshToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, refreshTokenCookies.clear().toString())
                .build();
    }

    private ResponseEntity<TokenResponse> sessionResponse(AuthSession session) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, refreshTokenCookies.issue(session.refreshToken()).toString())
                .body(TokenResponse.bearer(session.accessToken()));
    }


}
