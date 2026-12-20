package com.experio.core.auth.oauth;

import com.experio.core.auth.oauth.OAuthProperties.Provider;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The HTTP side of the OAuth 2.0 authorization code flow, for Google and GitHub:
 * build the login URL, trade the returned code for an access token, ask who the user is.
 * <p>
 * The code is exchanged server to server, with the client secret and the PKCE verifier, so only this
 * service ever holds the provider's access token. It is used once, here, and never stored.
 */
@Component
class OAuthClient {

    static final String GOOGLE = "google";
    static final String GITHUB = "github";

    private static final ParameterizedTypeReference<Map<String, Object>> JSON_OBJECT = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<List<Map<String, Object>>> JSON_ARRAY = new ParameterizedTypeReference<>() {
    };
    private static final MediaType GITHUB_JSON = MediaType.parseMediaType("application/vnd.github+json");

    private final RestClient http;

    OAuthClient(RestClient.Builder builder) {
        // A slow provider must not hold a request thread for minutes
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(10));
        this.http = builder.requestFactory(requestFactory).build();
    }

    /** Where the browser is sent to log in at the provider. */
    URI authorizationUri(String providerId, Provider provider, String redirectUri, String state, String codeChallenge) {
        UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(provider.authorizationUri())
                .queryParam("response_type", "code")
                .queryParam("client_id", provider.clientId())
                .queryParam("redirect_uri", redirectUri)
                .queryParam("scope", String.join(" ", provider.scopes()))
                // Comes back unchanged with the code; compared with the cookie: login CSRF protection
                .queryParam("state", state)
                // PKCE: only whoever holds the verifier (this server) can redeem the code
                .queryParam("code_challenge", codeChallenge)
                .queryParam("code_challenge_method", "S256");
        if (GOOGLE.equals(providerId)) {
            uri.queryParam("prompt", "select_account"); // let users with several Google accounts choose
        }
        return uri.build().encode().toUri();
    }

    /** Redeems the code and returns who the user is at the provider. */
    OAuthIdentity identify(String providerId, Provider provider, String code, String codeVerifier, String redirectUri) {
        try {
            String accessToken = exchangeCode(provider, code, codeVerifier, redirectUri);
            return switch (providerId) {
                case GOOGLE -> google(provider, accessToken);
                case GITHUB -> github(provider, accessToken);
                default -> throw new OAuthLoginException("provider_unavailable", "Unknown provider " + providerId);
            };
        } catch (RestClientException e) {
            throw new OAuthLoginException("provider_error", providerId + " request failed: " + e.getMessage(), e);
        }
    }

    private String exchangeCode(Provider provider, String code, String codeVerifier, String redirectUri) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", redirectUri);
        form.add("client_id", provider.clientId());
        form.add("client_secret", provider.clientSecret());
        form.add("code_verifier", codeVerifier);

        Map<String, Object> response = http.post()
                .uri(provider.tokenUri())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .accept(MediaType.APPLICATION_JSON) // GitHub answers form-encoded without it
                .body(form)
                .retrieve()
                .body(JSON_OBJECT);
        // GitHub reports a bad code with 200 and an "error" field instead of a 4xx
        if (response == null || !(response.get("access_token") instanceof String token) || token.isBlank()) {
            throw new OAuthLoginException("provider_error",
                    "No access token from the token endpoint: " + (response == null ? null : response.get("error")));
        }
        return token;
    }

    /** OpenID Connect userinfo: "sub" is the stable id, "email_verified" says Google checked the address. */
    private OAuthIdentity google(Provider provider, String accessToken) {
        Map<String, Object> info = http.get()
                .uri(provider.userInfoUri())
                .headers(headers -> headers.setBearerAuth(accessToken))
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(JSON_OBJECT);
        if (info == null || !(info.get("sub") instanceof String subject)) {
            throw new OAuthLoginException("provider_error", "Google userinfo without a subject");
        }
        return new OAuthIdentity(GOOGLE, subject, text(info.get("email")),
                Boolean.TRUE.equals(info.get("email_verified")), text(info.get("name")));
    }

    /** The profile email on GitHub may be hidden or unverified: the verified primary one comes from /user/emails. */
    private OAuthIdentity github(Provider provider, String accessToken) {
        Map<String, Object> user = http.get()
                .uri(provider.userInfoUri())
                .headers(headers -> headers.setBearerAuth(accessToken))
                .accept(GITHUB_JSON)
                .retrieve()
                .body(JSON_OBJECT);
        if (user == null || !(user.get("id") instanceof Number id)) {
            throw new OAuthLoginException("provider_error", "GitHub user without an id");
        }
        List<Map<String, Object>> emails = http.get()
                .uri(provider.emailsUri())
                .headers(headers -> headers.setBearerAuth(accessToken))
                .accept(GITHUB_JSON)
                .retrieve()
                .body(JSON_ARRAY);
        Optional<String> verifiedPrimary = Optional.ofNullable(emails).orElse(List.of()).stream()
                .filter(email -> Boolean.TRUE.equals(email.get("primary")) && Boolean.TRUE.equals(email.get("verified")))
                .map(email -> text(email.get("email")))
                .filter(email -> email != null)
                .findFirst();
        String name = Optional.ofNullable(text(user.get("name"))).orElse(text(user.get("login")));
        return new OAuthIdentity(GITHUB, String.valueOf(id.longValue()), verifiedPrimary.orElse(null),
                verifiedPrimary.isPresent(), name);
    }

    private static String text(Object value) {
        return value instanceof String s && !s.isBlank() ? s : null;
    }
}
