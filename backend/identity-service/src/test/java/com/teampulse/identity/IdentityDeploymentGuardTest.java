package com.teampulse.identity;

import com.teampulse.identity.security.IdentityDeploymentGuard;
import com.teampulse.identity.security.JwtSecurityConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdentityDeploymentGuardTest {

    @Test
    void deployedProfilesFailClosedWithoutProductionHs256Secret() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("production");
        assertThatThrownBy(() -> new IdentityDeploymentGuard(environment, "", "", "")
                .run(new DefaultApplicationArguments(new String[0])))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtSecurityConfiguration().jwtDecoder(environment,
                "https://identity.example", "teampulse-api", ""))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void deployedAndLocalProfilesCannotBeCombined() {
        for (String[] profiles : new String[][]{
                {"production", "test"}, {"test", "production"}, {"production", "local"}
        }) {
            MockEnvironment environment = new MockEnvironment();
            environment.setActiveProfiles(profiles);
            assertThatThrownBy(() -> new JwtSecurityConfiguration().jwtDecoder(environment,
                    "https://identity.example", "teampulse-api", "test-only-secret-that-is-long-enough"))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void productionRequiresStrongSharedHs256Secret() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("production");
        environment.setProperty("TEAM_PULSE_JWT_SECRET", "too-short");
        assertThatThrownBy(() -> new IdentityDeploymentGuard(environment,
                "https://identity.example", "teampulse-api", "workload-secret-at-least-thirty-two-bytes")
                .run(new DefaultApplicationArguments(new String[0])))
                .isInstanceOf(IllegalStateException.class);

        environment.setProperty("TEAM_PULSE_JWT_SECRET", "production-only-secret-at-least-32-bytes-long");
        assertThatCode(() -> new IdentityDeploymentGuard(environment,
                "https://identity.example", "teampulse-api", "workload-secret-at-least-thirty-two-bytes")
                .run(new DefaultApplicationArguments(new String[0])))
                .doesNotThrowAnyException();
    }
}
