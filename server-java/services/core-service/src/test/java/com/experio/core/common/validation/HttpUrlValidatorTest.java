package com.experio.core.common.validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class HttpUrlValidatorTest {

    private final HttpUrlValidator validator = new HttpUrlValidator();

    @ParameterizedTest
    @ValueSource(strings = {
            "https://github.com/vaibhav",
            "http://localhost:3000/portfolio",
            "HTTPS://www.linkedin.com/in/someone?trk=x#top",
    })
    void accepts_absoluteHttpAndHttpsUrls(String url) {
        assertThat(validator.isValid(url, null)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "javascript:alert(1)",                    // stored XSS through <a href>
            "data:text/html,<script>alert(1)</script>",
            "ftp://files.example.com",
            "//evil.example.com",                     // scheme-relative
            "https://",                               // no host
            "github.com/vaibhav",                     // not absolute
            "https://google.com@evil.example.com",    // user-info phishing trick
            "https://example.com/\"onmouseover=alert(1)",
            "https://exa mple.com",
            " https://example.com",
    })
    void rejects_everythingElse(String url) {
        assertThat(validator.isValid(url, null)).isFalse();
    }

    @Test
    void null_isLeftToNotNull_andTooLongIsRejected() {
        assertThat(validator.isValid(null, null)).isTrue();
        assertThat(validator.isValid("https://example.com/" + "a".repeat(HttpUrlValidator.MAX_LENGTH), null)).isFalse();
    }
}
