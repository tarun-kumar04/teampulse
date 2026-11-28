package com.teampulse.eventtracking.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Configuration
public class JwtSecurityConfiguration {
    private static final Set<String> ALLOWED_ROLES = Set.of("EMPLOYEE", "MANAGER", "ADMIN");
    private static final Set<String> DEPLOYED_PROFILES = Set.of("prod", "production", "staging");
    private static final String LOCAL_ISSUER = "http://teampulse.local/issuer";

    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        configuration.setAllowedOrigins(List.of("*"));
        configuration.setAllowedMethods(
                List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
        );
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setExposedHeaders(List.of("X-Correlation-Id"));
        configuration.setAllowCredentials(false);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);

        return source;
    }

    @Bean
    public JwtDecoder jwtDecoder(Environment environment,
                                 @Value("${teampulse.jwt.issuer:}") String issuer,
                                 @Value("${teampulse.jwt.audience:}") String audience,
                                 @Value("${teampulse.jwt.local-secret:}") String localSecret) {
        boolean local = environment.acceptsProfiles(Profiles.of("local"));
        if (local && List.of(environment.getActiveProfiles()).stream().anyMatch(DEPLOYED_PROFILES::contains)) {
            throw new IllegalStateException("Local JWT configuration is forbidden in deployed profiles.");
        }
        if (issuer.isBlank() || audience.isBlank()) {
            throw new IllegalStateException("JWT issuer and API audience must be configured.");
        }
        if (local != LOCAL_ISSUER.equals(issuer)) {
            throw new IllegalStateException("The local JWT issuer is permitted only in the local profile.");
        }

        NimbusJwtDecoder decoder;
        if (local) {
            byte[] key = localSecret.getBytes(StandardCharsets.UTF_8);
            if (key.length < 32) {
                throw new IllegalStateException("TEAM_PULSE_LOCAL_JWT_SECRET must contain at least 32 bytes.");
            }
            decoder = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(key, "HmacSHA256"))
                    .macAlgorithm(MacAlgorithm.HS256).build();
        } else {
            String productionSecret = environment.getProperty("TEAM_PULSE_JWT_SECRET", "");
            if (productionSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
                throw new IllegalStateException("TEAM_PULSE_JWT_SECRET must contain at least 32 bytes.");
            }
            decoder = NimbusJwtDecoder.withSecretKey(
                    new SecretKeySpec(productionSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
                    .macAlgorithm(MacAlgorithm.HS256).build();
        }
        OAuth2TokenValidator<Jwt> audienceValidator = jwt -> jwt.getAudience() != null
                && jwt.getAudience().contains(audience) ? OAuth2TokenValidatorResult.success() : invalidToken();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ofSeconds(30)), new JwtIssuerValidator(issuer),
                audienceValidator, this::validateRequiredClaims));
        return decoder;
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setPrincipalClaimName("employee_id");
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Collection<String> roles = jwt.getClaimAsStringList("roles");
            return roles == null ? List.of() : roles.stream()
                    .<GrantedAuthority>map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList();
        });
        return converter;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAuthenticationConverter converter,
                                            SecurityProblemSupport problemSupport,
                                            CorsConfigurationSource corsConfigurationSource) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/v1", "/v1/**").hasAnyRole("EMPLOYEE", "MANAGER")
                        .anyRequest().denyAll())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(problemSupport.authenticationEntryPoint())
                        .accessDeniedHandler(problemSupport.accessDeniedHandler()))
                .oauth2ResourceServer(resource -> resource
                        .authenticationEntryPoint(problemSupport.authenticationEntryPoint())
                        .accessDeniedHandler(problemSupport.accessDeniedHandler())
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(converter)))
                .build();
    }

    private OAuth2TokenValidatorResult validateRequiredClaims(Jwt jwt) {
        Object employeeId = jwt.getClaims().get("employee_id");
        Object rawRoles = jwt.getClaims().get("roles");
        if (!(jwt.getClaims().get("sub") instanceof String subject) || subject.isBlank()
                || jwt.getIssuedAt() == null || jwt.getExpiresAt() == null || jwt.getNotBefore() == null
                || jwt.getIssuedAt().isAfter(Instant.now().plusSeconds(30))
                || !jwt.getExpiresAt().isAfter(jwt.getIssuedAt())
                || !(employeeId instanceof String id)) {
            return invalidToken();
        }
        try {
            if (!UUID.fromString(id).toString().equalsIgnoreCase(id)) {
                return invalidToken();
            }
        } catch (IllegalArgumentException exception) {
            return invalidToken();
        }
        if (!(rawRoles instanceof Collection<?> roles) || roles.isEmpty()
                || roles.stream().anyMatch(role -> !(role instanceof String value) || !ALLOWED_ROLES.contains(value))) {
            return invalidToken();
        }
        return OAuth2TokenValidatorResult.success();
    }

    private static OAuth2TokenValidatorResult invalidToken() {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Token is invalid.", null));
    }
}