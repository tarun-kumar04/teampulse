package com.teampulse.identity.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Set;

@Component
public class IdentityDeploymentGuard implements ApplicationRunner {
    private static final Set<String> DEPLOYED = Set.of("prod", "production", "staging");
    private final Environment environment;
    private final String issuer;
    private final String audience;
    private final String workloadToken;

    public IdentityDeploymentGuard(Environment environment,
            @Value("${teampulse.jwt.issuer:}") String issuer,
            @Value("${teampulse.jwt.audience:}") String audience,
            @Value("${teampulse.identity.workload-token:}") String workloadToken) {
        this.environment = environment;
        this.issuer = issuer;
        this.audience = audience;
        this.workloadToken = workloadToken;
    }

    @Override
    public void run(ApplicationArguments args) {
        Set<String> profiles = Set.of(environment.getActiveProfiles());
        boolean deployed = profiles.stream().anyMatch(DEPLOYED::contains);
        boolean localOrTest = profiles.contains("local") || profiles.contains("test");
        if (deployed && localOrTest) throw new IllegalStateException("Local/test profiles are forbidden with deployed profiles.");
        if (deployed && (issuer.isBlank() || audience.isBlank()
                || environment.getProperty("TEAM_PULSE_JWT_SECRET", "").getBytes(StandardCharsets.UTF_8).length < 32
                || workloadToken.getBytes(StandardCharsets.UTF_8).length < 32)) {
            throw new IllegalStateException("Production requires issuer, audience, a 32-byte JWT secret, and a 32-byte workload token.");
        }
    }
}
