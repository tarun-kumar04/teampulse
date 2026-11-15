package com.teampulse.habit;

import com.teampulse.habit.security.HttpIdentityAuthorizationClient;
import com.teampulse.habit.security.IdentityAuthorizationClient;
import com.teampulse.habit.security.IdentityUnavailableException;
import com.teampulse.habit.security.LocalIdentityAuthorizationClient;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdentityAuthorizationProfileTest {

    @Test
    void productionProfilesAlwaysSelectOnlyHttpIdentityClient() {
        for (String[] profiles : new String[][]{
                {"production"},
                {"production", "test"},
                {"test", "production"},
                {"production", "local"}
        }) {
            try (AnnotationConfigApplicationContext context = context(profiles,
                    Map.of("teampulse.identity.local-memberships",
                            UUID.randomUUID() + ":" + UUID.randomUUID() + ":7"))) {
                assertThat(context.getBeansOfType(LocalIdentityAuthorizationClient.class)).isEmpty();
                assertThat(context.getBeansOfType(HttpIdentityAuthorizationClient.class)).hasSize(1);
                assertThat(context.getBeansOfType(IdentityAuthorizationClient.class)).hasSize(1);
            }
        }
    }

    @Test
    void productionCannotAuthorizeFromLocalMembershipsWhenIdentityConfigIsMissing() {
        UUID teamId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        String localMembership = viewerId + ":" + teamId + ":1," + ownerId + ":" + teamId + ":2";

        try (AnnotationConfigApplicationContext context = context(new String[]{"production", "test"},
                Map.of("teampulse.identity.local-memberships", localMembership))) {
            IdentityAuthorizationClient client = context.getBean(IdentityAuthorizationClient.class);
            assertThatThrownBy(() -> client.authorize(teamId, viewerId, java.util.List.of(ownerId)))
                    .isInstanceOf(IdentityUnavailableException.class);
        }
    }

    @Test
    void localAndTestProfilesSelectOnlyLocalIdentityClient() {
        for (String[] profiles : new String[][]{{"local"}, {"test"}}) {
            try (AnnotationConfigApplicationContext context = context(profiles, Map.of())) {
                assertThat(context.getBeansOfType(LocalIdentityAuthorizationClient.class)).hasSize(1);
                assertThat(context.getBeansOfType(HttpIdentityAuthorizationClient.class)).isEmpty();
                assertThat(context.getBeansOfType(IdentityAuthorizationClient.class)).hasSize(1);
            }
        }
    }

    private AnnotationConfigApplicationContext context(String[] profiles, Map<String, Object> properties) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.getEnvironment().setActiveProfiles(profiles);
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("profile-test", properties));
        context.registerBean(RestClient.Builder.class, () -> RestClient.builder());
        context.register(LocalIdentityAuthorizationClient.class, HttpIdentityAuthorizationClient.class);
        context.refresh();
        return context;
    }
}