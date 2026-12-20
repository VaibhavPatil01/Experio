package com.experio.notification.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.net.URI;

/**
 * @param jwkSetUri core-service's JWKS endpoint (its public signing keys)
 * @param issuer    the {@code iss} claim core-service puts in its tokens; anything else is rejected
 */
@Validated
@ConfigurationProperties(prefix = "experio.jwt")
public record JwtProperties(@NotNull URI jwkSetUri, @NotBlank String issuer) {
}
