package com.teampulse.identity.security;

import com.nimbusds.jose.jwk.JWK;
import org.springframework.security.oauth2.jose.jws.JwsAlgorithm;

public record ApplicationSigningKey(JWK signingJwk, JwsAlgorithm algorithm, String kid) {
}
