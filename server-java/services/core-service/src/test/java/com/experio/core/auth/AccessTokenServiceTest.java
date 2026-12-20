package com.experio.core.auth;

import com.experio.core.user.User;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessTokenServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-24T10:00:00Z");
    private static final UUID USER_ID = UUID.fromString("0192f3a1-7c2b-7000-8000-000000000001");

    private RSAKey signingKey;
    private AccessTokenService accessTokenService;
    private User user;

    @BeforeEach
    void setUp() throws JOSEException {
        signingKey = new RSAKeyGenerator(2048).keyID("test-key").generate();

        // Resource locations are not needed here: the encoder is built directly from the in-memory key
        JwtProperties properties = new JwtProperties("experio-core", Duration.ofMinutes(15), "test-key", null, null);

        accessTokenService = new AccessTokenService(
                encoderFor(signingKey), properties, Clock.fixed(NOW, ZoneOffset.UTC));

        user = new User("jwt@example.com", "Jwt User");
        ReflectionTestUtils.setField(user, "id", USER_ID);
    }

    @Test
    void issue_createsSignedJwt_withExpectedClaims() throws Exception {
        AccessToken token = accessTokenService.issue(user);

        Jwt jwt = decoderAt(NOW).decode(token.value());

        assertThat(jwt.getHeaders()).containsEntry("kid", "test-key");
        assertThat(jwt.getClaimAsString("iss")).isEqualTo("experio-core");
        assertThat(jwt.getSubject()).isEqualTo(USER_ID.toString());
        assertThat(jwt.getClaimAsStringList(AccessTokenService.ROLES_CLAIM)).containsExactly("USER");
        assertThat(jwt.getIssuedAt()).isEqualTo(NOW);
        assertThat(jwt.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
        assertThat(jwt.getId()).isNotBlank();
        assertThat(token.expiresAt()).isEqualTo(jwt.getExpiresAt());
    }

    @Test
    void issue_doesNotPutPersonalDataInTheToken() throws Exception {
        Jwt jwt = decoderAt(NOW).decode(accessTokenService.issue(user).value());

        assertThat(jwt.getClaims()).doesNotContainKeys("email", "displayName", "name");
    }

    @Test
    void decode_rejectsTokenWhosePayloadWasTampered() {
        String[] parts = accessTokenService.issue(user).value().split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        String forgedPayload = payload.replace("\"USER\"", "\"ADMIN\"");
        String forgedToken = parts[0] + "."
                + Base64.getUrlEncoder().withoutPadding().encodeToString(forgedPayload.getBytes(StandardCharsets.UTF_8))
                + "." + parts[2];

        assertThatThrownBy(() -> decoderAt(NOW).decode(forgedToken))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void decode_rejectsTokenSignedWithAnotherKey() throws JOSEException {
        RSAKey attackerKey = new RSAKeyGenerator(2048).keyID("test-key").generate();
        AccessTokenService attackerService = new AccessTokenService(
                encoderFor(attackerKey),
                new JwtProperties("experio-core", Duration.ofMinutes(15), "test-key", null, null),
                Clock.fixed(NOW, ZoneOffset.UTC));

        String attackerToken = attackerService.issue(user).value();

        assertThatThrownBy(() -> decoderAt(NOW).decode(attackerToken))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void decode_rejectsExpiredToken() {
        String token = accessTokenService.issue(user).value();

        assertThatThrownBy(() -> decoderAt(NOW.plus(Duration.ofMinutes(16)).plusSeconds(1)).decode(token))
                .isInstanceOf(JwtException.class)
                .hasMessageContaining("expired");
    }

    private static NimbusJwtEncoder encoderFor(RSAKey key) {
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
    }

    /** A decoder that verifies with OUR public key and treats {@code now} as the current time. */
    private NimbusJwtDecoder decoderAt(Instant now) throws Exception {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(signingKey.toRSAPublicKey()).build();
        JwtTimestampValidator timestampValidator = new JwtTimestampValidator();
        timestampValidator.setClock(Clock.fixed(now, ZoneOffset.UTC));
        decoder.setJwtValidator(timestampValidator);
        return decoder;
    }
}
