package com.teampulse.habit;

import com.teampulse.habit.security.HttpIdentityAuthorizationClient;
import com.teampulse.habit.security.IdentityUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class HttpIdentityAuthorizationClientTest {

    @Test
    void missingOrNonHttpsIdentityConfigurationFailsClosed() {
        UUID teamId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        HttpIdentityAuthorizationClient unconfigured = new HttpIdentityAuthorizationClient(
                RestClient.builder(), new MockEnvironment());
        assertThatThrownBy(() -> unconfigured.authorize(teamId, viewerId, List.of()))
                .isInstanceOf(IdentityUnavailableException.class);

        MockEnvironment nonHttpsEnvironment = new MockEnvironment()
                .withProperty("teampulse.identity.base-url", "http://identity.internal")
                .withProperty("TEAM_PULSE_IDENTITY_WORKLOAD_TOKEN", "test-token");
        HttpIdentityAuthorizationClient nonHttps = new HttpIdentityAuthorizationClient(
                RestClient.builder(), nonHttpsEnvironment);
        assertThatThrownBy(() -> nonHttps.authorize(teamId, viewerId, List.of()))
                .isInstanceOf(IdentityUnavailableException.class);
    }

        @Test
        void mapsTheSerializedIdentityAuthorizationResponseIncludingLifecycleGenerations() {
        UUID teamId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://identity.example/internal/v1/team-membership/authorize"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer workload-token"))
                .andRespond(withSuccess("""
                        {"viewerAuthorized":true,"viewerMembershipVersion":4,
                         "ownerMembershipVersions":{"%s":9},
                         "ownerLifecycleGenerations":{"%s":3}}
                        """.formatted(ownerId, ownerId), MediaType.APPLICATION_JSON));

        var result = new HttpIdentityAuthorizationClient(builder.build(), "https://identity.example", "workload-token")
                .authorize(teamId, viewerId, List.of(ownerId));

        assertThat(result.viewerAuthorized()).isTrue();
        assertThat(result.viewerMembershipVersion()).isEqualTo(4L);
        assertThat(result.ownerMembershipVersions()).containsEntry(ownerId, 9L);
        assertThat(result.ownerLifecycleGenerations()).containsEntry(ownerId, 3L);
        server.verify();
    }

    @Test
    void missingOrUnmatchedLifecycleGenerationMapFailsClosed() {
        UUID teamId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID otherOwnerId = UUID.randomUUID();

        RestClient.Builder missingBuilder = RestClient.builder();
        MockRestServiceServer.bindTo(missingBuilder).build()
                .expect(requestTo("https://identity.example/internal/v1/team-membership/authorize"))
                .andRespond(withSuccess("""
                        {"viewerAuthorized":true,"viewerMembershipVersion":1,
                         "ownerMembershipVersions":{"%s":1}}
                        """.formatted(ownerId), MediaType.APPLICATION_JSON));
        var missingClient = new HttpIdentityAuthorizationClient(
                missingBuilder.build(), "https://identity.example", "workload-token");
        assertThatThrownBy(() -> missingClient.authorize(teamId, viewerId, List.of(ownerId)))
                .isInstanceOf(IdentityUnavailableException.class);

        RestClient.Builder unmatchedBuilder = RestClient.builder();
        MockRestServiceServer.bindTo(unmatchedBuilder).build()
                .expect(requestTo("https://identity.example/internal/v1/team-membership/authorize"))
                .andRespond(withSuccess("""
                        {"viewerAuthorized":true,"viewerMembershipVersion":1,
                         "ownerMembershipVersions":{"%s":1},
                         "ownerLifecycleGenerations":{"%s":2}}
                        """.formatted(ownerId, otherOwnerId), MediaType.APPLICATION_JSON));
        var unmatchedClient = new HttpIdentityAuthorizationClient(
                unmatchedBuilder.build(), "https://identity.example", "workload-token");
        assertThatThrownBy(() -> unmatchedClient.authorize(teamId, viewerId, List.of(ownerId)))
                .isInstanceOf(IdentityUnavailableException.class);
    }

    @Test
    void zeroAndNegativeLifecycleGenerationsFailClosed() {
        for (long generation : List.of(0L, -1L)) {
            UUID teamId = UUID.randomUUID();
            UUID viewerId = UUID.randomUUID();
            UUID ownerId = UUID.randomUUID();
            RestClient.Builder builder = RestClient.builder();
            MockRestServiceServer.bindTo(builder).build()
                    .expect(requestTo("https://identity.example/internal/v1/team-membership/authorize"))
                    .andRespond(withSuccess("""
                            {"viewerAuthorized":true,"viewerMembershipVersion":1,
                             "ownerMembershipVersions":{"%s":1},
                             "ownerLifecycleGenerations":{"%s":%d}}
                            """.formatted(ownerId, ownerId, generation), MediaType.APPLICATION_JSON));
            var client = new HttpIdentityAuthorizationClient(
                    builder.build(), "https://identity.example", "workload-token");

            assertThatThrownBy(() -> client.authorize(teamId, viewerId, List.of(ownerId)))
                    .isInstanceOf(IdentityUnavailableException.class);
        }
    }

    @Test
    void preservesDeniedViewerAndRejectsOwnerMapsOnDeniedResponse() {
        UUID teamId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        RestClient.Builder deniedBuilder = RestClient.builder();
        MockRestServiceServer.bindTo(deniedBuilder).build()
                .expect(requestTo("https://identity.example/internal/v1/team-membership/authorize"))
                .andRespond(withSuccess("""
                        {"viewerAuthorized":false,"viewerMembershipVersion":null,
                         "ownerMembershipVersions":{},"ownerLifecycleGenerations":{}}
                        """, MediaType.APPLICATION_JSON));
        var denied = new HttpIdentityAuthorizationClient(
                deniedBuilder.build(), "https://identity.example", "workload-token")
                .authorize(teamId, viewerId, List.of(ownerId));
        assertThat(denied.viewerAuthorized()).isFalse();
        assertThat(denied.ownerMembershipVersions()).isEmpty();
        assertThat(denied.ownerLifecycleGenerations()).isEmpty();

        RestClient.Builder unsafeBuilder = RestClient.builder();
        MockRestServiceServer.bindTo(unsafeBuilder).build()
                .expect(requestTo("https://identity.example/internal/v1/team-membership/authorize"))
                .andRespond(withSuccess("""
                        {"viewerAuthorized":false,"viewerMembershipVersion":null,
                         "ownerMembershipVersions":{"%s":1},"ownerLifecycleGenerations":{"%s":2}}
                        """.formatted(ownerId, ownerId), MediaType.APPLICATION_JSON));
        var unsafe = new HttpIdentityAuthorizationClient(
                unsafeBuilder.build(), "https://identity.example", "workload-token");
        assertThatThrownBy(() -> unsafe.authorize(teamId, viewerId, List.of(ownerId)))
                .isInstanceOf(IdentityUnavailableException.class);
    }

    @Test
    void malformedAndServerErrorIdentityResponsesFailClosed() {
        UUID teamId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        RestClient.Builder malformedBuilder = RestClient.builder();
        MockRestServiceServer malformedServer = MockRestServiceServer.bindTo(malformedBuilder).build();
        malformedServer.expect(requestTo("https://identity.example/internal/v1/team-membership/authorize"))
                .andRespond(withSuccess("{\"viewerAuthorized\":true}", MediaType.APPLICATION_JSON));
        var malformedClient = new HttpIdentityAuthorizationClient(
                malformedBuilder.build(), "https://identity.example", "workload-token");
        assertThatThrownBy(() -> malformedClient.authorize(teamId, viewerId, List.of(ownerId)))
                .isInstanceOf(IdentityUnavailableException.class);

        RestClient.Builder failureBuilder = RestClient.builder();
        MockRestServiceServer failureServer = MockRestServiceServer.bindTo(failureBuilder).build();
        failureServer.expect(requestTo("https://identity.example/internal/v1/team-membership/authorize"))
                .andRespond(withServerError());
        var failureClient = new HttpIdentityAuthorizationClient(
                failureBuilder.build(), "https://identity.example", "workload-token");
        assertThatThrownBy(() -> failureClient.authorize(teamId, viewerId, List.of(ownerId)))
                .isInstanceOf(IdentityUnavailableException.class);
    }
}