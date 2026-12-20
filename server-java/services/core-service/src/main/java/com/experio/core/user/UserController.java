package com.experio.core.user;

import com.experio.core.auth.RefreshTokenCookies;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/{version}/users")
class UserController {

    private final UserService userService;
    private final AccountDeletionService accountDeletionService;
    private final RefreshTokenCookies refreshTokenCookies;

    UserController(UserService userService, AccountDeletionService accountDeletionService,
                   RefreshTokenCookies refreshTokenCookies) {
        this.userService = userService;
        this.accountDeletionService = accountDeletionService;
        this.refreshTokenCookies = refreshTokenCookies;
    }

    @GetMapping(path = "/me", version = "1")
    UserResponse me(@AuthenticationPrincipal Jwt jwt) {
        UUID userId = UUID.fromString(jwt.getSubject());
        return userService.findById(userId)
                .map(UserResponse::from)
                .orElseThrow(() -> new UserNotFoundException(userId));
    }

    /**
     * Deletes the caller's account. 204 also clears the refresh-token cookie, so the browser forgets
     * the (already revoked) session at once.
     */
    @DeleteMapping(path = "/me", version = "1")
    ResponseEntity<Void> deleteMe(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody DeleteAccountRequest body) {
        accountDeletionService.deleteAccount(UUID.fromString(jwt.getSubject()), body.password());
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, refreshTokenCookies.clear().toString())
                .build();
    }
}
