package com.teampulse.identity.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class JwtSigningHs256Test {
    private static final String SECRET = "test-production-secret-with-at-least-64-bytes-for-hmac-algorithm-tests-0123456789";
    private static final String ISSUER = "https://identity.example.test";
    private static final String AUDIENCE = "teampulse-api";

    @Test
    void productionIssuerSignsHs256WithTheSharedSecretAndDecoderAcceptsIt() throws Exception {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("production");
        environment.setProperty("TEAM_PULSE_JWT_SECRET", SECRET);

        JwtSigningConfiguration signingConfiguration = new JwtSigningConfiguration();
        ApplicationSigningKey signingKey = signingConfiguration.applicationSigningKey(
                environment, ISSUER, AUDIENCE, "", SECRET);
        JwtEncoder encoder = signingConfiguration.jwtEncoder(signingKey);
        Instant now = Instant.now();
        UUID employeeId = UUID.randomUUID();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject("synthetic-employee")
                .audience(List.of(AUDIENCE))
                .issuedAt(now.minusSeconds(1))
                .notBefore(now.minusSeconds(2))
                .expiresAt(now.plusSeconds(60))
                .id(UUID.randomUUID().toString())
                .claim("employee_id", employeeId.toString())
                .claim("roles", List.of("EMPLOYEE"))
                .build();
        String token = encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).keyId(signingKey.kid()).build(), claims)).getTokenValue();

        assertThat(SignedJWT.parse(token).getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.HS256);
        JwtDecoder decoder = new JwtSecurityConfiguration().jwtDecoder(environment, ISSUER, AUDIENCE, "");
        assertThat(decoder.decode(token).getClaimAsString("employee_id")).isEqualTo(employeeId.toString());
    }
}
