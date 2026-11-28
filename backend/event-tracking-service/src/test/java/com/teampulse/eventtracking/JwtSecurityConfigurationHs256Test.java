package com.teampulse.eventtracking;

import com.nimbusds.jose.JWSAlgorithm;
import com.teampulse.eventtracking.security.JwtSecurityConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.time.Instant;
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
        JwtDecoder decoder = new JwtSecurityConfiguration().jwtDecoder(environment, ISSUER, AUDIENCE, "");

        String hs256 = TestTokens.token(UUID.randomUUID().toString(), List.of("EMPLOYEE"), ISSUER,
                AUDIENCE, Instant.now().plusSeconds(60), SECRET, JWSAlgorithm.HS256);
        String hs512 = TestTokens.token(UUID.randomUUID().toString(), List.of("EMPLOYEE"), ISSUER,
                AUDIENCE, Instant.now().plusSeconds(60), SECRET, JWSAlgorithm.HS512);

        assertThat(decoder.decode(hs256).getClaimAsStringList("roles")).containsExactly("EMPLOYEE");
        assertThatThrownBy(() -> decoder.decode(hs512)).isInstanceOf(JwtException.class);
    }
}
