package com.experio.core.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * Parses with {@link URI} instead of a regex: the parser rejects spaces, quotes and angle brackets
 * (which could break out of an HTML attribute) and tells us the scheme and host reliably.
 */
public class HttpUrlValidator implements ConstraintValidator<HttpUrl, String> {

    static final int MAX_LENGTH = 300;

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        if (value.length() > MAX_LENGTH || !value.equals(value.strip())) {
            return false;
        }
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            return scheme != null
                    && (scheme.toLowerCase(Locale.ROOT).equals("http") || scheme.toLowerCase(Locale.ROOT).equals("https"))
                    && uri.getHost() != null
                    && uri.getUserInfo() == null; // "https://google.com@evil.example" is a classic phishing trick
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
