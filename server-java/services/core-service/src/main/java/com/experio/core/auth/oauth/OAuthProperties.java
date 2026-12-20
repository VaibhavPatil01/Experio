package com.experio.core.auth.oauth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * @param redirectBaseUrl public address of the API; callbacks go to
 *                        {@code <redirectBaseUrl>/api/v1/auth/oauth/<provider>/callback}
 * @param successUrl      frontend page after a successful login (the refresh cookie is set by then)
 * @param failureUrl      frontend page after a failed login; gets {@code ?oauthError=<reason>}
 * @param providers       keyed by provider id ("google", "github")
 */
@Validated
@ConfigurationProperties(prefix = "experio.auth.oauth")
public record OAuthProperties(
        @NotBlank String redirectBaseUrl,
        @NotBlank String successUrl,
        @NotBlank String failureUrl,
        @NotEmpty Map<String, @Valid Provider> providers
) {

    /** A provider without a client id is switched off. */
    Optional<Provider> enabled(String providerId) {
        return Optional.ofNullable(providers.get(providerId)).filter(Provider::enabled);
    }

    String callbackUrl(String providerId) {
        return redirectBaseUrl.replaceAll("/+$", "") + "/api/v1/auth/oauth/" + providerId + "/callback";
    }

    /**
     * @param emailsUri only GitHub: the list of the user's emails with their verified flag
     */
    public record Provider(
            String clientId,
            String clientSecret,
            @NotBlank String authorizationUri,
            @NotBlank String tokenUri,
            @NotBlank String userInfoUri,
            String emailsUri,
            @NotEmpty List<String> scopes
    ) {
        boolean enabled() {
            return clientId != null && !clientId.isBlank();
        }
    }
}
