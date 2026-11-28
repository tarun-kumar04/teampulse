package com.teampulse.notification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
public class SecurityConfiguration {
    private static final Set<String> ROLES = Set.of("EMPLOYEE", "MANAGER", "ADMIN");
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

    @Bean JwtDecoder jwtDecoder(Environment env, @Value("${teampulse.jwt.issuer:}") String issuer,
            @Value("${teampulse.jwt.audience:}") String audience, @Value("${teampulse.jwt.local-secret:}") String secret) {
        boolean local = env.acceptsProfiles(Profiles.of("local", "test"));
        if (local && env.acceptsProfiles(Profiles.of("prod", "production", "staging"))) throw new IllegalStateException("Local authentication cannot be used in deployed profiles");
        if (issuer.isBlank() || audience.isBlank()) throw new IllegalStateException("JWT issuer and audience required");
        if (!local && LOCAL_ISSUER.equals(issuer)) throw new IllegalStateException("Local issuer forbidden");
        NimbusJwtDecoder decoder;
        if (local) {
            byte[] key = secret.getBytes(StandardCharsets.UTF_8);
            if (key.length < 32) throw new IllegalStateException("Local JWT secret must be at least 32 bytes");
            decoder = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(key, "HmacSHA256")).macAlgorithm(MacAlgorithm.HS256).build();
        } else {
            String productionSecret = env.getProperty("TEAM_PULSE_JWT_SECRET", "");
            if (productionSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
                throw new IllegalStateException("TEAM_PULSE_JWT_SECRET must contain at least 32 bytes.");
            }
            if (!issuer.startsWith("https://")) throw new IllegalStateException("HTTPS issuer required");
            decoder = NimbusJwtDecoder.withSecretKey(
                    new SecretKeySpec(productionSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
                    .macAlgorithm(MacAlgorithm.HS256).build();
        }
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(Duration.ofSeconds(30)),
                new JwtIssuerValidator(issuer), jwt -> jwt.getAudience() != null && jwt.getAudience().contains(audience) ? ok() : bad(), SecurityConfiguration::claims));
        return decoder;
    }

    static OAuth2TokenValidatorResult claims(Jwt jwt) {
        Object employee = jwt.getClaims().get("employee_id"), roles = jwt.getClaims().get("roles");
        if (jwt.getSubject() == null || jwt.getSubject().isBlank() || jwt.getId() == null || jwt.getId().isBlank()
                || jwt.getIssuedAt() == null || jwt.getNotBefore() == null || jwt.getExpiresAt() == null
                || jwt.getIssuedAt().isAfter(Instant.now().plusSeconds(30)) || !jwt.getExpiresAt().isAfter(jwt.getIssuedAt())
                || !(employee instanceof String e) || !isUuid(e) || !(roles instanceof Collection<?> r) || r.isEmpty()
                || r.stream().anyMatch(x -> !(x instanceof String s) || !ROLES.contains(s))) return bad();
        Object teams = jwt.getClaims().get("team_ids");
        if (teams != null && (!(teams instanceof Collection<?> t) || t.stream().anyMatch(x -> !(x instanceof String s) || !isUuid(s)))) return bad();
        return ok();
    }
    static boolean isUuid(String value) { try { return UUID.fromString(value).toString().equalsIgnoreCase(value); } catch (IllegalArgumentException ex) { return false; } }
    private static OAuth2TokenValidatorResult ok() { return OAuth2TokenValidatorResult.success(); }
    private static OAuth2TokenValidatorResult bad() { return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token")); }

    @Bean SecurityFilterChain security(HttpSecurity http, CorsConfigurationSource corsConfigurationSource) throws Exception {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> jwt.getClaimAsStringList("roles").stream().<org.springframework.security.core.GrantedAuthority>map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList());
        return http.csrf(AbstractHttpConfigurer::disable).cors(cors -> cors.configurationSource(corsConfigurationSource)).sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new OncePerRequestFilter() {
                    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
                        response.setHeader("Cache-Control", "private, no-store"); chain.doFilter(request, response);
                    }
                }, SecurityContextHolderFilter.class)
                .authorizeHttpRequests(a -> a.requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                    .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/v1/me/notification-preferences", "/v1/me/notifications").hasAnyRole("EMPLOYEE", "MANAGER")
                        .requestMatchers(HttpMethod.PATCH, "/v1/me/notification-preferences", "/v1/me/notifications/*/read").hasAnyRole("EMPLOYEE", "MANAGER")
                        .anyRequest().denyAll())
                .exceptionHandling(e -> e.authenticationEntryPoint((req, res, ex) -> problem(res, 401))
                        .accessDeniedHandler((req, res, ex) -> problem(res, 403)))
                .oauth2ResourceServer(o -> o.authenticationEntryPoint((req, res, ex) -> problem(res, 401))
                        .accessDeniedHandler((req, res, ex) -> problem(res, 403)).jwt(j -> j.jwtAuthenticationConverter(converter))).build();
    }
    private static void problem(HttpServletResponse response, int status) throws IOException {
        response.setStatus(status); response.setContentType("application/problem+json");
        response.getWriter().write("{\"status\":" + status + ",\"title\":\"" + (status == 401 ? "Unauthorized" : "Forbidden") + "\"}");
    }
}