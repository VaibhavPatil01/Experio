package com.experio.notification;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Plays the role of core-service in tests: a throwaway RSA key signs real tokens, and the decoder
 * trusts that key instead of downloading core-service's JWKS.
 * <p>
 * MockMvc tests can fake the authentication ({@code jwt()} post-processor), but a WebSocket client
 * goes over a real network connection, so it needs a real, signed token.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestJwtConfiguration {

    private static final String ISSUER = "experio-core";
    private static final RSAKey SIGNING_KEY = generateKey();

    @Bean
    @Primary
    JwtDecoder testJwtDecoder() throws JOSEException {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(SIGNING_KEY.toRSAPublicKey()).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
        return decoder;
    }

    @Bean
    TestTokens testTokens() {
        return new TestTokens(new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(SIGNING_KEY))));
    }

    private static RSAKey generateKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("test-key").generate();
        }
        catch (JOSEException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public static final class TestTokens {

        private final JwtEncoder encoder;

        TestTokens(JwtEncoder encoder) {
            this.encoder = encoder;
        }

        public String valid(UUID user) {
            return issue(user, Instant.now().plus(Duration.ofMinutes(15)));
        }

        /** Expired beyond the decoder's 60 s clock-skew allowance. */
        public String expired(UUID user) {
            return issue(user, Instant.now().minus(Duration.ofMinutes(5)));
        }

        private String issue(UUID user, Instant expiresAt) {
            JwtClaimsSet claims = JwtClaimsSet.builder()
                    .issuer(ISSUER)
                    .subject(user.toString())
                    .issuedAt(expiresAt.minus(Duration.ofMinutes(15)))
                    .expiresAt(expiresAt)
                    .build();
            JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(SIGNING_KEY.getKeyID()).build();
            return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        }
    }
}
