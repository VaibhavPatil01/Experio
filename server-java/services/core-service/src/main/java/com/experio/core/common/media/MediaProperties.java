package com.experio.core.common.media;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Where uploaded files (profile pictures, resumes) are stored: Cloudinary, the same account the Node
 * app used, so existing picture URLs keep working. Without credentials uploads answer 503.
 *
 * @param apiBaseUrl Cloudinary's upload API; a test points it at a fake server
 * @param folder     prefix of every file, so one Cloudinary account can serve several environments
 */
@Validated
@ConfigurationProperties(prefix = "experio.media.cloudinary")
public record MediaProperties(
        String cloudName,
        String apiKey,
        String apiSecret,
        @NotBlank String apiBaseUrl,
        @NotBlank String folder
) {

    boolean configured() {
        return notBlank(cloudName) && notBlank(apiKey) && notBlank(apiSecret);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
