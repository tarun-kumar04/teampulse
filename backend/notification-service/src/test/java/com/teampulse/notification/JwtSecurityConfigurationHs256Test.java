package com.teampulse.notification;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtSecurityConfigurationHs256Test {
    private static final String SECRET = "test-production-secret-with-at-least-64-bytes-for-hmac-algorithm-tests-0123456789";
    private static final String ISSUER = "https://identity.example.test";
    private static final String AUDIENCE = "teampulse-api";

    @Test
    void productionDecoderUsesSharedSecretAndRejectsNonHs256Tokens() throws Exception {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("production");
        environment.setProperty("TEAM_PULSE_JWT_SECRET", SECRET);
        JwtDecoder decoder = new SecurityConfiguration().jwtDecoder(environment, ISSUER, AUDIENCE, "");

        String hs256 = token(JWSAlgorithm.HS256);
        String hs512 = token(JWSAlgorithm.HS512);

        assertThat(decoder.decode(hs256).getClaimAsString("employee_id")).isNotBlank();
        assertThatThrownBy(() -> decoder.decode(hs512)).isInstanceOf(JwtException.class);
    }

    private String token(JWSAlgorithm algorithm) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .subject("synthetic-employee")
                .jwtID(UUID.randomUUID().toString())
                .audience(AUDIENCE)
                .issueTime(Date.from(now.minusSeconds(1)))
                .notBeforeTime(Date.from(now.minusSeconds(2)))
                .expirationTime(Date.from(now.plusSeconds(60)))
                .claim("employee_id", UUID.randomUUID().toString())
                .claim("roles", List.of("EMPLOYEE"))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(algorithm), claims);
        jwt.sign(new MACSigner(SECRET));
        return jwt.serialize();
    }
}
