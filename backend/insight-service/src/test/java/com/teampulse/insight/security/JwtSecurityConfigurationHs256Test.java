package com.teampulse.insight.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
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

    private JwtDecoder decoder;

    @BeforeEach
    void setUp() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("production");
        environment.setProperty("TEAM_PULSE_JWT_SECRET", SECRET);
        decoder = new JwtSecurityConfiguration().jwtDecoder(environment, ISSUER, AUDIENCE, "");
    }

    @Test
    void productionDecoderAcceptsHs256AndRejectsOtherAlgorithms() throws Exception {
        assertThat(decoder.decode(token(JWSAlgorithm.HS256)).getClaimAsString("employee_id")).isNotBlank();
        assertThatThrownBy(() -> decoder.decode(token(JWSAlgorithm.HS512)))
                .isInstanceOf(JwtException.class);
    }

    private String token(JWSAlgorithm algorithm) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .subject("synthetic-employee")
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
