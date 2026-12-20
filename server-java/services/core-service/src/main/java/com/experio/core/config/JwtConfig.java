package com.experio.core.config;

import com.experio.core.auth.JwtProperties;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.jwt.*;

import java.io.IOException;
import java.io.InputStream;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;

@Configuration(proxyBeanMethods = false)
public class JwtConfig {

    @Bean
    RSAKey jwtSigningKey(JwtProperties properties) {
        RSAPublicKey publicKey = readKey(properties.publicKeyLocation(), RsaKeyConverters.x509()::convert);
        RSAPrivateKey privateKey = readKey(properties.privateKeyLocation(), RsaKeyConverters.pkcs8()::convert);

        return new RSAKey.Builder(publicKey)
                .privateKey(privateKey)
                .keyID(properties.keyId())
                .build();
    }

    @Bean
    JwtEncoder jwtEncoder(RSAKey jwtSigningKey) {
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwtSigningKey)));
    }

    @Bean
    JwtDecoder jwtDecoder(RSAKey jwtSigningKey, JwtProperties properties) throws JOSEException {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(jwtSigningKey.toRSAPublicKey()).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(properties.issuer()));
        return decoder;
    }


    private static <T> T readKey(Resource location, KeyReader<T> reader) {
        try (InputStream in = location.getInputStream()) {
            return reader.read(in);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read JWT key from " + location
                    + ". Generate keys or set JWT_PRIVATE_KEY_LOCATION / JWT_PUBLIC_KEY_LOCATION.", e);
        }
    }

    @FunctionalInterface
    private interface KeyReader<T> {
        T read(InputStream in) throws IOException;
    }
}
