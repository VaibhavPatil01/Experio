package com.experio.core.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties(prefix = "experio.auth")
public record AuthProperties(
        @NotBlank String emailVerificationUrl,
        @NotNull Duration emailVerificationTtl,
        @NotNull Duration refreshTokenTtl,
        @NotNull @Valid RefreshCookie refreshCookie
) {

    public record RefreshCookie(boolean secure, @NotBlank String sameSite) {
    }
}
