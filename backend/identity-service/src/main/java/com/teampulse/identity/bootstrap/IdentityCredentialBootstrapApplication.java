package com.teampulse.identity.bootstrap;

import com.teampulse.identity.config.PasswordEncoderConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

import java.util.Arrays;

/** Isolated non-web launcher; provisioning is available only with an explicit opt-in argument. */
@SpringBootConfiguration
@EnableAutoConfiguration
@EntityScan("com.teampulse.identity.domain")
@EnableJpaRepositories("com.teampulse.identity.repository")
@Import({PasswordEncoderConfiguration.class, DemoCredentialBootstrapService.class,
        DemoCredentialBootstrapRunner.class})
public class IdentityCredentialBootstrapApplication {
    private static final String REQUIRED_ARGUMENT = "--" + DemoCredentialBootstrapRunner.ENABLED_PROPERTY + "=true";

    public static void main(String[] args) {
        if (Arrays.stream(args).noneMatch(REQUIRED_ARGUMENT::equals)) {
            throw new IllegalArgumentException("Explicit opt-in is required: " + REQUIRED_ARGUMENT);
        }
        SpringApplication application = new SpringApplication(IdentityCredentialBootstrapApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.run(args);
    }
}
