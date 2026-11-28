package com.teampulse.identity.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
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
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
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

    @Bean
    public JwtDecoder jwtDecoder(
            Environment environment,
            @Value("${teampulse.jwt.issuer:}") String issuer,
            @Value("${teampulse.jwt.audience:}") String audience,
            @Value("${teampulse.jwt.local-secret:}") String localSecret) {

        List<String> profiles = List.of(environment.getActiveProfiles());

        boolean localMode = environment.acceptsProfiles(Profiles.of("local"))
                || environment.acceptsProfiles(Profiles.of("test"));

        if (profiles.stream().anyMatch(DEPLOYED::contains) && localMode) {
            throw new IllegalStateException(
                    "Local/test JWT configuration cannot be combined with deployed profiles.");
        }

        if (issuer.isBlank() || audience.isBlank()) {
            throw new IllegalStateException("Trusted JWT issuer and audience must be configured.");
        }

        NimbusJwtDecoder decoder;

        if (localMode && profiles.stream().noneMatch(DEPLOYED::contains)) {
            if (localSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
                throw new IllegalStateException("Local JWT secret must contain at least 32 bytes.");
            }

            decoder = NimbusJwtDecoder.withSecretKey(
                            new SecretKeySpec(
                                    localSecret.getBytes(StandardCharsets.UTF_8),
                                    "HmacSHA256"))
                    .macAlgorithm(MacAlgorithm.HS256)
                    .build();

        } else {
            String productionSecret = environment.getProperty("TEAM_PULSE_JWT_SECRET", "");
            if (productionSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
                throw new IllegalStateException("TEAM_PULSE_JWT_SECRET must contain at least 32 bytes.");
            }
            decoder = NimbusJwtDecoder.withSecretKey(
                    new SecretKeySpec(productionSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
                    .macAlgorithm(MacAlgorithm.HS256).build();
        }

        OAuth2TokenValidator<Jwt> audienceValidator = jwt ->
                jwt.getAudience().contains(audience)
                        ? OAuth2TokenValidatorResult.success()
                        : invalid("Token audience is invalid.");

        decoder.setJwtValidator(
                new DelegatingOAuth2TokenValidator<>(
                        new JwtTimestampValidator(Duration.ofSeconds(30)),
                        new JwtIssuerValidator(issuer),
                        audienceValidator,
                        this::validateClaims));

        return decoder;
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();

        converter.setPrincipalClaimName("employee_id");

        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Collection<String> roles = jwt.getClaimAsStringList("roles");

            if (roles == null) {
                return List.of();
            }

            return roles.stream()
                    .map(role -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + role))
                    .toList();
        });

        return converter;
    }

    /**
     * Assignment/local testing CORS configuration.
     * Allows requests from any origin without enabling credentialed cookies.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        configuration.setAllowedOriginPatterns(List.of("*"));
        configuration.setAllowedMethods(
                List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setAllowCredentials(false);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);

        return source;
    }

    @Bean
    SecurityFilterChain identitySecurityFilterChain(
            HttpSecurity http,
            JwtAuthenticationConverter jwtAuthenticationConverter,
            WorkloadAuthenticationFilter workloadFilter,
            IdentitySecurityProblemSupport problemSupport,
            CorsConfigurationSource corsConfigurationSource) throws Exception {

        return http
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(workloadFilter, UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/v1/auth/login").permitAll()
                        .requestMatchers("/internal/**").hasAuthority("ROLE_INTERNAL_SERVICE")
                        .requestMatchers("/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/v1/me/**").authenticated()
                        .anyRequest().denyAll())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(problemSupport.entryPoint())
                        .accessDeniedHandler(problemSupport.deniedHandler()))
                .oauth2ResourceServer(resource -> resource
                        .authenticationEntryPoint(problemSupport.entryPoint())
                        .accessDeniedHandler(problemSupport.deniedHandler())
                        .jwt(jwt ->
                                jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
                .build();
    }

    private OAuth2TokenValidatorResult validateClaims(Jwt jwt) {
        Object employeeId = jwt.getClaims().get("employee_id");
        Object rawRoles = jwt.getClaims().get("roles");

        if (jwt.getSubject() == null || jwt.getSubject().isBlank()
                || jwt.getIssuedAt() == null
                || jwt.getExpiresAt() == null
                || jwt.getNotBefore() == null
                || !(employeeId instanceof String id)
                || !(rawRoles instanceof Collection<?> roles)
                || roles.isEmpty()) {
            return invalid("Required JWT claims are missing.");
        }

        try {
            UUID.fromString(id);
        } catch (IllegalArgumentException ex) {
            return invalid("employee_id is invalid.");
        }

        if (roles.stream().anyMatch(
                role -> !(role instanceof String value) || !ROLES.contains(value))) {
            return invalid("JWT roles are invalid.");
        }

        Instant now = Instant.now();

        if (jwt.getIssuedAt().isAfter(now.plusSeconds(30))
                || !jwt.getExpiresAt().isAfter(jwt.getIssuedAt())) {
            return invalid("JWT time claims are invalid.");
        }

        return OAuth2TokenValidatorResult.success();
    }

    private static OAuth2TokenValidatorResult invalid(String description) {
        return OAuth2TokenValidatorResult.failure(
                new OAuth2Error("invalid_token", description, null));
    }
}
