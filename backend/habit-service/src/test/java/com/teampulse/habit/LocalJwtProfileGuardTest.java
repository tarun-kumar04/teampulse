package com.teampulse.habit;

import com.teampulse.habit.security.LocalJwtProfileGuard;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.core.env.StandardEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalJwtProfileGuardTest {

    private static final String LOCAL_ISSUER = "http://teampulse.local/issuer";

    @Test
    void allowsLocalIssuerOnlyInLocalProfile() {
        StandardEnvironment local = new StandardEnvironment();
        local.setActiveProfiles("local");
        assertThatCode(() -> new LocalJwtProfileGuard(local, LOCAL_ISSUER)
                .run(new DefaultApplicationArguments(new String[0]))).doesNotThrowAnyException();

        StandardEnvironment deployed = new StandardEnvironment();
        deployed.setActiveProfiles("production");
        assertThatThrownBy(() -> new LocalJwtProfileGuard(deployed, LOCAL_ISSUER)
                .run(new DefaultApplicationArguments(new String[0])))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsLocalAndDeployedProfilesTogether() {
        StandardEnvironment mixed = new StandardEnvironment();
        mixed.setActiveProfiles("local", "staging");

        assertThatThrownBy(() -> new LocalJwtProfileGuard(mixed, LOCAL_ISSUER)
                .run(new DefaultApplicationArguments(new String[0])))
                .isInstanceOf(IllegalStateException.class);
    }
}
