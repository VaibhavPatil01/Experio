package com.experio.core.auth;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/{version}/auth")
class JwksController {

    private final Map<String, Object> publicJwks;

    JwksController(RSAKey jwtSigningKey) {
        this.publicJwks = new JWKSet(jwtSigningKey.toPublicJWK()).toJSONObject();
    }

    @GetMapping(path = "/jwks", version = "1")
    Map<String, Object> jwks() {
        return publicJwks;
    }
}
