package com.teampulse.eventtracking;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

final class TestTokens {
    static final String SECRET = "test-only-secret-at-least-32-bytes-long";
    static final String ISSUER = "http://teampulse.local/issuer";
    private TestTokens() { }

    static String token(UUID employee, String... roles) throws Exception {
        return token(employee.toString(), List.of(roles), ISSUER, "teampulse-api", Instant.now().plusSeconds(300), SECRET);
    }

    static String token(String employee, List<String> roles, String issuer, String audience, Instant expires, String secret) throws Exception {
        return token(employee, roles, issuer, audience, expires, secret, JWSAlgorithm.HS256);
    }

    static String token(String employee, List<String> roles, String issuer, String audience, Instant expires,
                        String secret, JWSAlgorithm algorithm) throws Exception {
        Instant now = Instant.now();
        var claims = new JWTClaimsSet.Builder().subject("test-subject").issuer(issuer).audience(audience)
                .issueTime(Date.from(now.minusSeconds(120))).notBeforeTime(Date.from(now.minusSeconds(120)))
                .expirationTime(Date.from(expires)).claim("employee_id", employee).claim("roles", roles).build();
        var jwt = new SignedJWT(new JWSHeader(algorithm), claims);
        jwt.sign(new MACSigner(secret));
        return jwt.serialize();
    }
}