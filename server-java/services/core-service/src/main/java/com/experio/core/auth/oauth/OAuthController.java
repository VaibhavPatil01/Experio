package com.experio.core.auth.oauth;

import com.experio.core.auth.AuthProperties;
import com.experio.core.auth.IssuedRefreshToken;
import com.experio.core.auth.RefreshTokenCookies;
import com.experio.core.auth.RefreshTokenService;
import com.experio.core.auth.SecureTokens;
import com.experio.core.auth.oauth.OAuthProperties.Provider;
import com.experio.core.user.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;

/**
 * "Sign in with Google / GitHub", as two browser redirects (no JSON):
 * <ol>
 *   <li>{@code GET /auth/oauth/{provider}}: the frontend's button links here. We create a random
 *       {@code state} and a PKCE verifier, keep both in a short-lived cookie, and redirect to the provider.</li>
 *   <li>{@code GET /auth/oauth/{provider}/callback}: the provider sends the browser back with a code.
 *       The state must match the cookie; the code is redeemed with the verifier; the user is found or
 *       created; the refresh cookie is set and the browser goes to the frontend, which calls
 *       {@code POST /auth/refresh} to get its access token.</li>
 * </ol>
 * Stateless on the server (the cookie carries the flow), so any instance can handle the callback.
 * Tokens never appear in a URL, where browser history, logs and Referer headers would keep them.
 */
@RestController
@RequestMapping("/api/{version}/auth/oauth")
class OAuthController {

    static final String STATE_COOKIE = "experio_oauth";
    private static final String STATE_COOKIE_PATH = "/api/v1/auth/oauth";
    private static final Duration STATE_TTL = Duration.ofMinutes(10);

    private static final Logger log = LoggerFactory.getLogger(OAuthController.class);

    private final OAuthProperties properties;
    private final OAuthClient client;
    private final OAuthLoginService loginService;
    private final RefreshTokenService refreshTokenService;
    private final RefreshTokenCookies refreshTokenCookies;
    private final AuthProperties authProperties;

    OAuthController(OAuthProperties properties, OAuthClient client, OAuthLoginService loginService,
                    RefreshTokenService refreshTokenService, RefreshTokenCookies refreshTokenCookies,
                    AuthProperties authProperties) {
        this.properties = properties;
        this.client = client;
        this.loginService = loginService;
        this.refreshTokenService = refreshTokenService;
        this.refreshTokenCookies = refreshTokenCookies;
        this.authProperties = authProperties;
    }

    @GetMapping(path = "/{provider}", version = "1")
    ResponseEntity<Void> start(@PathVariable String provider) {
        Provider config = properties.enabled(provider).orElseThrow(() -> new OAuthProviderNotFoundException(provider));
        String state = SecureTokens.generate();
        String verifier = SecureTokens.generate(); // 43 URL-safe characters, as PKCE requires
        URI location = client.authorizationUri(provider, config, properties.callbackUrl(provider), state, challenge(verifier));

        return ResponseEntity.status(HttpStatus.FOUND)
                .location(location)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, stateCookie(provider + "." + state + "." + verifier, STATE_TTL).toString())
                .build();
    }

    @GetMapping(path = "/{provider}/callback", version = "1")
    ResponseEntity<Void> callback(@PathVariable String provider,
                                  @RequestParam(required = false) String code,
                                  @RequestParam(required = false) String state,
                                  @RequestParam(required = false) String error,
                                  @CookieValue(name = STATE_COOKIE, required = false) String flowCookie) {
        // The flow cookie is single-use: cleared whatever happens
        String clearFlow = stateCookie("", Duration.ZERO).toString();
        try {
            Provider config = properties.enabled(provider)
                    .orElseThrow(() -> new OAuthLoginException("provider_unavailable", "Provider off: " + provider));
            if (error != null) {
                // "access_denied" = the user pressed Cancel on the provider's consent screen
                throw new OAuthLoginException("access_denied".equals(error) ? "cancelled" : "provider_error",
                        provider + " returned error " + error);
            }
            String verifier = verifierFor(provider, state, flowCookie);
            if (code == null || code.isBlank()) {
                throw new OAuthLoginException("provider_error", provider + " callback without a code");
            }

            OAuthIdentity identity = client.identify(provider, config, code, verifier, properties.callbackUrl(provider));
            User user = loginService.signIn(identity);
            IssuedRefreshToken session = refreshTokenService.startSession(user);

            return redirect(URI.create(properties.successUrl()))
                    .header(HttpHeaders.SET_COOKIE, clearFlow, refreshTokenCookies.issue(session).toString())
                    .build();
        } catch (OAuthLoginException e) {
            log.info("Sign-in with {} failed ({}): {}", provider, e.reason(), e.getMessage());
            URI failure = UriComponentsBuilder.fromUriString(properties.failureUrl())
                    .queryParam("oauthError", e.reason())
                    .build().encode().toUri();
            return redirect(failure).header(HttpHeaders.SET_COOKIE, clearFlow).build();
        }
    }

    /**
     * The state in the URL must equal the one we put in the cookie. A forged callback (someone else's
     * code, sent to log the victim into the attacker's account: "login CSRF") has no matching cookie.
     */
    private static String verifierFor(String provider, String state, String flowCookie) {
        String[] parts = flowCookie == null ? new String[0] : flowCookie.split("\\.", 3);
        boolean valid = parts.length == 3 && parts[0].equals(provider) && state != null
                && MessageDigest.isEqual(parts[1].getBytes(StandardCharsets.US_ASCII), state.getBytes(StandardCharsets.US_ASCII));
        if (!valid) {
            throw new OAuthLoginException("invalid_state", "State missing or not matching the flow cookie");
        }
        return parts[2];
    }

    /** PKCE S256: base64url(SHA-256(verifier)). The provider stores it and checks the verifier later. */
    static String challenge(String verifier) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java runtime", e);
        }
    }

    /**
     * SameSite=Lax, not Strict: the callback is a navigation coming FROM the provider's site, and a
     * Strict cookie would not be sent with it. Lax still keeps it off cross-site POSTs and subrequests.
     */
    private ResponseCookie stateCookie(String value, Duration maxAge) {
        return ResponseCookie.from(STATE_COOKIE, value)
                .httpOnly(true)
                .secure(authProperties.refreshCookie().secure())
                .sameSite("Lax")
                .path(STATE_COOKIE_PATH)
                .maxAge(maxAge)
                .build();
    }

    private static ResponseEntity.HeadersBuilder<?> redirect(URI location) {
        return ResponseEntity.status(HttpStatus.FOUND).location(location).cacheControl(CacheControl.noStore());
    }
}
