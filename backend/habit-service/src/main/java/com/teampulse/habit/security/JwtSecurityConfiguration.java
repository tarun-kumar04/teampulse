package com.teampulse.habit.security;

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
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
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

    @Bean
    public JwtDecoder jwtDecoder(
            Environment environment,
            @Value("${teampulse.jwt.issuer:}") String issuer,
            @Value("${teampulse.jwt.audience:}") String audience,
            @Value("${teampulse.jwt.local-secret:}") String localSecret) {
        boolean localProfile = environment.acceptsProfiles(Profiles.of("local"));
        List<String> activeProfiles = List.of(environment.getActiveProfiles());

        if (localProfile && activeProfiles.stream().anyMatch(DEPLOYED_PROFILES::contains)) {
            throw new IllegalStateException("The local JWT issuer cannot be enabled with a deployed profile.");
        }
        if (issuer.isBlank() || audience.isBlank()) {
            throw new IllegalStateException("JWT issuer and API audience must be configured.");
        }

        NimbusJwtDecoder decoder;
        if (localProfile) {
            if (localSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
                throw new IllegalStateException("TEAM_PULSE_LOCAL_JWT_SECRET must contain at least 32 bytes.");
            }
            decoder = NimbusJwtDecoder.withSecretKey(
                            new SecretKeySpec(localSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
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

        OAuth2TokenValidator<Jwt> audienceValidator = jwt -> jwt.getAudience().contains(audience)
                ? OAuth2TokenValidatorResult.success()
                : invalidToken("Token audience is invalid.");
        OAuth2TokenValidator<Jwt> claimsValidator = this::validateRequiredClaims;
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ofSeconds(30)),
                new JwtIssuerValidator(issuer),
                audienceValidator,
                claimsValidator));
        return decoder;
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Collection<String> roles = jwt.getClaimAsStringList("roles");
            if (roles == null) {
                return List.of();
            }
                return roles.stream()
                    .<GrantedAuthority>map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                    .toList();
        });
        converter.setPrincipalClaimName("employee_id");
        return converter;
    }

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
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            JwtAuthenticationConverter jwtAuthenticationConverter,
                                            SecurityProblemSupport problemSupport,
                                            CorsConfigurationSource corsConfigurationSource) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                    .requestMatchers(HttpMethod.GET, "/v1/teams/*/shared-habits",
                        "/v1/teams/*/shared-habits/*").hasAnyRole("EMPLOYEE", "MANAGER")
                        .requestMatchers(HttpMethod.PUT, "/v1/habits/*/shares/*").hasAnyRole("EMPLOYEE", "MANAGER")
                        .requestMatchers(HttpMethod.DELETE, "/v1/habits/*/shares/*").hasAnyRole("EMPLOYEE", "MANAGER")
                        .requestMatchers("/v1/habits", "/v1/habits/**").hasAnyRole("EMPLOYEE", "MANAGER")
                        .anyRequest().denyAll())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(problemSupport.authenticationEntryPoint())
                        .accessDeniedHandler(problemSupport.accessDeniedHandler()))
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .authenticationEntryPoint(problemSupport.authenticationEntryPoint())
                        .accessDeniedHandler(problemSupport.accessDeniedHandler())
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
                .build();
    }

    private OAuth2TokenValidatorResult validateRequiredClaims(Jwt jwt) {
        Object employeeId = jwt.getClaims().get("employee_id");
        Object rawRoles = jwt.getClaims().get("roles");
        Object subject = jwt.getClaims().get("sub");
        if (!(subject instanceof String subjectValue) || subjectValue.isBlank()
                || jwt.getIssuedAt() == null || jwt.getExpiresAt() == null || jwt.getNotBefore() == null) {
            return invalidToken("Required token claims are missing.");
        }
        Instant now = Instant.now();
        if (jwt.getIssuedAt().isAfter(now.plusSeconds(30))
                || !jwt.getExpiresAt().isAfter(jwt.getIssuedAt())) {
            return invalidToken("Token time claims are invalid.");
        }
        if (!(employeeId instanceof String employeeIdValue)) {
            return invalidToken("Required token claims are invalid.");
        }
        try {
            UUID.fromString(employeeIdValue);
        } catch (IllegalArgumentException exception) {
            return invalidToken("Required token claims are invalid.");
        }
        if (!(rawRoles instanceof Collection<?> roles) || roles.isEmpty()
                || roles.stream().anyMatch(role -> !(role instanceof String value) || !ALLOWED_ROLES.contains(value))) {
            return invalidToken("Required token claims are invalid.");
        }
        return OAuth2TokenValidatorResult.success();
    }

    private static OAuth2TokenValidatorResult invalidToken(String description) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", description, null));
    }
}
