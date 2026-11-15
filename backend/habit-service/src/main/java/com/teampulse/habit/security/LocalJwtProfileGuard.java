package com.teampulse.habit.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.util.Set;

@Component
public class LocalJwtProfileGuard implements ApplicationRunner {

    private static final Set<String> DEPLOYED_PROFILES = Set.of("prod", "production", "staging");
    private static final String LOCAL_ISSUER = "http://teampulse.local/issuer";

    private final Environment environment;
    private final String issuer;

    public LocalJwtProfileGuard(Environment environment,
                                @Value("${teampulse.jwt.issuer:}") String issuer) {
        this.environment = environment;
        this.issuer = issuer;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean localProfile = environment.acceptsProfiles(Profiles.of("local"));
        boolean hasDeployedProfile = Set.of(environment.getActiveProfiles()).stream()
                .anyMatch(DEPLOYED_PROFILES::contains);
        if (hasDeployedProfile && (localProfile || LOCAL_ISSUER.equals(issuer))) {
            throw new IllegalStateException("Local JWT configuration is forbidden in deployed profiles.");
        }
        if (localProfile && !LOCAL_ISSUER.equals(issuer)) {
            throw new IllegalStateException("The local profile must use the documented local JWT issuer.");
        }
        if (!localProfile && LOCAL_ISSUER.equals(issuer)) {
            throw new IllegalStateException("The local JWT issuer cannot be enabled outside the local profile.");
        }
    }
}
