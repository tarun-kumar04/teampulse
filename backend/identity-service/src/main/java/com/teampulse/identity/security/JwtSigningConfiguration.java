package com.teampulse.identity.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.nio.charset.StandardCharsets;

@Configuration
public class JwtSigningConfiguration {

    @Bean
    JwtEncoder jwtEncoder(ApplicationSigningKey signingKey) {
        JWKSource<SecurityContext> source = new ImmutableJWKSet<>(
            new JWKSet(signingKey.signingJwk()));
        return new NimbusJwtEncoder(source);
    }

    @Bean
    public ApplicationSigningKey applicationSigningKey(
            Environment environment,
            @Value("${teampulse.jwt.issuer:}") String issuer,
            @Value("${teampulse.jwt.audience:teampulse-api}") String audience,
            @Value("${teampulse.jwt.local-secret:}") String localSecret,
            @Value("${teampulse.jwt.secret:}") String productionSecret) {

        if (issuer.isBlank() || audience.isBlank()) {
            throw new IllegalStateException("JWT issuer and audience must be configured.");
        }

        boolean localMode = environment.acceptsProfiles(Profiles.of("local", "test"));
        boolean deployed = environment.acceptsProfiles(Profiles.of("prod", "production", "staging"));
        if (deployed && localMode) {
            throw new IllegalStateException("Local JWT signing cannot be used in deployed profiles.");
        }

        String secret = localMode ? localSecret : productionSecret;
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(localMode
                    ? "TEAM_PULSE_LOCAL_JWT_SECRET must contain at least 32 bytes."
                    : "TEAM_PULSE_JWT_SECRET must contain at least 32 bytes.");
        }

        OctetSequenceKey signingJwk = new OctetSequenceKey.Builder(secret.getBytes(StandardCharsets.UTF_8))
                .keyID(localMode ? "teampulse-local" : "teampulse-production")
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.HS256)
                .build();
        return new ApplicationSigningKey(signingJwk,
                org.springframework.security.oauth2.jose.jws.MacAlgorithm.HS256,
                signingJwk.getKeyID());
    }
}
