package com.teampulse.habit;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.teampulse.habit.security.JwtSecurityConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtSecurityConfigurationTest {

        private static final String SECRET = "test-only-secret-for-hs256-and-hs512-algorithm-validation-0123456789-abcdefgh";
    private static final String ISSUER = "http://teampulse.local/issuer";
    private static final String AUDIENCE = "teampulse-api";

    private JwtDecoder decoder;

    @BeforeEach
    void setUp() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.setActiveProfiles("local");
        decoder = new JwtSecurityConfiguration().jwtDecoder(environment, ISSUER, AUDIENCE, SECRET);
    }

    @Test
    void validatesSignedJwtAndMapsEmployeeClaim() {
        UUID employeeId = UUID.randomUUID();
        Jwt jwt = decoder.decode(token(SECRET, ISSUER, AUDIENCE, employeeId, List.of("EMPLOYEE"),
                Instant.now().minusSeconds(1), Instant.now().plusSeconds(120)));

        assertThat(jwt.getClaimAsString("employee_id")).isEqualTo(employeeId.toString());
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("EMPLOYEE");
    }

    @Test
    void acceptsHs256AndRejectsHs512EvenWhenSignedWithTheSameKey() throws Exception {
        MockEnvironment productionEnvironment = new MockEnvironment();
        productionEnvironment.setActiveProfiles("production");
        productionEnvironment.setProperty("TEAM_PULSE_JWT_SECRET", SECRET);
        JwtDecoder productionDecoder = new JwtSecurityConfiguration().jwtDecoder(
                productionEnvironment, "https://identity.example.test", AUDIENCE, "");
        UUID employeeId = UUID.randomUUID();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer("https://identity.example.test")
                .subject("synthetic:" + employeeId)
                .audience(AUDIENCE)
                .issueTime(Date.from(Instant.now().minusSeconds(1)))
                .notBeforeTime(Date.from(Instant.now().minusSeconds(2)))
                .expirationTime(Date.from(Instant.now().plusSeconds(60)))
                .claim("employee_id", employeeId.toString())
                .claim("roles", List.of("EMPLOYEE"))
                .build();

        assertThat(productionDecoder.decode(token(SECRET, "https://identity.example.test", AUDIENCE, employeeId, List.of("EMPLOYEE"),
                Instant.now().minusSeconds(1), Instant.now().plusSeconds(60))).getClaimAsString("employee_id"))
                .isEqualTo(employeeId.toString());
        assertThatThrownBy(() -> productionDecoder.decode(sign(claims, JWSAlgorithm.HS512)))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsWrongSignatureIssuerAudienceAndExpiredToken() {
        UUID employeeId = UUID.randomUUID();
        assertThatThrownBy(() -> decoder.decode(token("another-test-secret-that-is-over-32-bytes", ISSUER,
                AUDIENCE, employeeId, List.of("EMPLOYEE"), Instant.now().minusSeconds(1), Instant.now().plusSeconds(60))))
                .isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(token(SECRET, "https://wrong.example", AUDIENCE,
                employeeId, List.of("EMPLOYEE"), Instant.now().minusSeconds(1), Instant.now().plusSeconds(60))))
                .isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(token(SECRET, ISSUER, "wrong-api",
                employeeId, List.of("EMPLOYEE"), Instant.now().minusSeconds(1), Instant.now().plusSeconds(60))))
                .isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(token(SECRET, ISSUER, AUDIENCE,
                employeeId, List.of("EMPLOYEE"), Instant.now().minusSeconds(120), Instant.now().minusSeconds(60))))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsMissingRequiredClaimsAndInvalidEmployeeId() {
        String missingRoles = tokenWithoutRoles(SECRET, UUID.randomUUID());
        assertThatThrownBy(() -> decoder.decode(missingRoles)).isInstanceOf(JwtException.class);

        String invalidEmployee = tokenWithEmployeeClaim(SECRET, "not-a-uuid");
        assertThatThrownBy(() -> decoder.decode(invalidEmployee)).isInstanceOf(JwtException.class);
    }

    private String token(String secret, String issuer, String audience, UUID employeeId, List<String> roles,
                         Instant issuedAt, Instant expiresAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject("synthetic:" + employeeId)
                .audience(List.of(audience))
                .issuedAt(issuedAt)
                .notBefore(issuedAt.minusSeconds(1))
                .expiresAt(expiresAt)
                .id(UUID.randomUUID().toString())
                .claim("employee_id", employeeId.toString())
                .claim("roles", roles)
                .build();
        return encode(secret, claims);
    }

    private String tokenWithoutRoles(String secret, UUID employeeId) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject("synthetic:" + employeeId)
                .audience(List.of(AUDIENCE))
                .issuedAt(Instant.now().minusSeconds(1))
                .notBefore(Instant.now().minusSeconds(2))
                .expiresAt(Instant.now().plusSeconds(60))
                .claim("employee_id", employeeId.toString())
                .build();
        return encode(secret, claims);
    }

    private String tokenWithEmployeeClaim(String secret, String employeeId) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject("synthetic:user")
                .audience(List.of(AUDIENCE))
                .issuedAt(Instant.now().minusSeconds(1))
                .notBefore(Instant.now().minusSeconds(2))
                .expiresAt(Instant.now().plusSeconds(60))
                .claim("employee_id", employeeId)
                .claim("roles", List.of("EMPLOYEE"))
                .build();
        return encode(secret, claims);
    }

    private String encode(String secret, JwtClaimsSet claims) {
        OctetSequenceKey key = new OctetSequenceKey.Builder(secret.getBytes(StandardCharsets.UTF_8))
                .keyID("unit-test-key")
                .algorithm(JWSAlgorithm.HS256)
                .build();
        JWKSource<SecurityContext> source = (selector, context) -> selector.select(new JWKSet(key));
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(source);
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).keyId("unit-test-key").build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

        private String sign(JWTClaimsSet claims, JWSAlgorithm algorithm) throws Exception {
                SignedJWT jwt = new SignedJWT(new JWSHeader(algorithm), claims);
                jwt.sign(new MACSigner(SECRET));
                return jwt.serialize();
        }
}
