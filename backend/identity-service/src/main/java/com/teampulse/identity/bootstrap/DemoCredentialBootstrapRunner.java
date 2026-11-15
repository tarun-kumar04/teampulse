package com.teampulse.identity.bootstrap;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Set;

@Component
@ConditionalOnProperty(name = DemoCredentialBootstrapRunner.ENABLED_PROPERTY, havingValue = "true")
public class DemoCredentialBootstrapRunner implements ApplicationRunner {
    static final String ENABLED_PROPERTY = "teampulse.identity.credentials-bootstrap.enabled";
    private static final Set<String> DEPLOYED_PROFILES = Set.of("prod", "production", "staging");

    private final Environment environment;
    private final ApplicationContext applicationContext;
    private final DemoCredentialBootstrapService bootstrapService;

    public DemoCredentialBootstrapRunner(Environment environment, ApplicationContext applicationContext,
                                         DemoCredentialBootstrapService bootstrapService) {
        this.environment = environment;
        this.applicationContext = applicationContext;
        this.bootstrapService = bootstrapService;
    }

    @Override
    public void run(ApplicationArguments args) {
        Set<String> profiles = Set.copyOf(Arrays.asList(environment.getActiveProfiles()));
        if (!profiles.contains("local") || profiles.stream().anyMatch(DEPLOYED_PROFILES::contains)) {
            throw new IllegalStateException("Demo credential bootstrap requires the local profile and is disabled in deployed profiles.");
        }
        if (applicationContext instanceof WebServerApplicationContext) {
            throw new IllegalStateException("Demo credential bootstrap must run through the dedicated non-web command.");
        }
        bootstrapService.bootstrap();
        System.out.println("Demo credentials were provisioned or recovered. The protected credential file is in secure-output.");
    }
}
