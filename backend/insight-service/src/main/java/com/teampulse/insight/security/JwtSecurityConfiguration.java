package com.teampulse.insight.security;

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
    private static final Set<String> ROLES = Set.of("EMPLOYEE", "MANAGER", "ADMIN");
    private static final Set<String> DEPLOYED = Set.of("prod", "production", "staging");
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
    JwtDecoder jwtDecoder(Environment environment,
            @Value("${teampulse.jwt.issuer:}") String issuer,
            @Value("${teampulse.jwt.audience:}") String audience,
            @Value("${teampulse.jwt.local-secret:}") String localSecret) {
        List<String> profiles = List.of(environment.getActiveProfiles());
        boolean localMode = environment.acceptsProfiles(Profiles.of("local")) || environment.acceptsProfiles(Profiles.of("test"));
        if (profiles.stream().anyMatch(DEPLOYED::contains) && localMode)
            throw new IllegalStateException("Local JWT configuration is forbidden with deployed profiles.");
        if (issuer.isBlank() || audience.isBlank()) throw new IllegalStateException("Trusted JWT issuer and audience are required.");
        if (localMode != LOCAL_ISSUER.equals(issuer) && !environment.acceptsProfiles(Profiles.of("test")))
            throw new IllegalStateException("The local issuer is permitted only in local/test profiles.");
        NimbusJwtDecoder decoder;
        if (localMode) {
            byte[] key = localSecret.getBytes(StandardCharsets.UTF_8);
            if (key.length < 32) throw new IllegalStateException("Local JWT secret must contain at least 32 bytes.");
            decoder = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(key, "HmacSHA256")).macAlgorithm(MacAlgorithm.HS256).build();
        } else {
            String productionSecret = environment.getProperty("TEAM_PULSE_JWT_SECRET", "");
            if (productionSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
                throw new IllegalStateException("TEAM_PULSE_JWT_SECRET must contain at least 32 bytes.");
            }
            decoder = NimbusJwtDecoder.withSecretKey(
                    new SecretKeySpec(productionSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
                    .macAlgorithm(MacAlgorithm.HS256).build();
        }
        OAuth2TokenValidator<Jwt> audienceCheck = jwt -> jwt.getAudience() != null && jwt.getAudience().contains(audience)
                ? OAuth2TokenValidatorResult.success() : invalid();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(Duration.ofSeconds(30)),
                new JwtIssuerValidator(issuer), audienceCheck, this::validateClaims));
        return decoder;
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setPrincipalClaimName("employee_id");
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Collection<String> roles = jwt.getClaimAsStringList("roles");
            return roles == null ? List.of() : roles.stream().<GrantedAuthority>
                    map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList();
        });
        return converter;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAuthenticationConverter converter,
                                            SecurityProblemSupport problems,
                                            CorsConfigurationSource corsConfigurationSource) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/v1/teams/*/insights").hasRole("MANAGER")
                        .requestMatchers(HttpMethod.GET, "/v1/me/insights").hasAnyRole("EMPLOYEE", "MANAGER")
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(problems.authenticationEntryPoint())
                        .accessDeniedHandler(problems.accessDeniedHandler()))
                .oauth2ResourceServer(resource -> resource.authenticationEntryPoint(problems.authenticationEntryPoint())
                        .accessDeniedHandler(problems.accessDeniedHandler())
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(converter)))
                .build();
    }

    private OAuth2TokenValidatorResult validateClaims(Jwt jwt) {
        Object employee = jwt.getClaims().get("employee_id");
        Object rawRoles = jwt.getClaims().get("roles");
        if (jwt.getSubject() == null || jwt.getSubject().isBlank() || jwt.getIssuedAt() == null
                || jwt.getExpiresAt() == null || jwt.getNotBefore() == null
                || jwt.getIssuedAt().isAfter(Instant.now().plusSeconds(30)) || !jwt.getExpiresAt().isAfter(jwt.getIssuedAt())
                || !(employee instanceof String id) || !(rawRoles instanceof Collection<?> roles) || roles.isEmpty()) return invalid();
        try { if (!UUID.fromString(id).toString().equalsIgnoreCase(id)) return invalid(); }
        catch (IllegalArgumentException ex) { return invalid(); }
        if (roles.stream().anyMatch(role -> !(role instanceof String value) || !ROLES.contains(value))) return invalid();
        Object teamIds = jwt.getClaims().get("team_ids");
        if (teamIds != null && (!(teamIds instanceof Collection<?> teams) || teams.stream().anyMatch(team -> {
            if (!(team instanceof String value)) return true;
            try { return !UUID.fromString(value).toString().equalsIgnoreCase(value); }
            catch (IllegalArgumentException ex) { return true; }
        }))) return invalid();
        return OAuth2TokenValidatorResult.success();
    }
    private static OAuth2TokenValidatorResult invalid() {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Required token claims are invalid.", null));
    }
}
