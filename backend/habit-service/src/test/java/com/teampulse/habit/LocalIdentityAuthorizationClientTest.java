package com.teampulse.habit;

import com.teampulse.habit.security.LocalIdentityAuthorizationClient;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class LocalIdentityAuthorizationClientTest {

    @Test
    void authorizesOnlyExplicitlyConfiguredLocalMemberships() {
        UUID teamId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        LocalIdentityAuthorizationClient client = new LocalIdentityAuthorizationClient(
                viewerId + ":" + teamId + ":4," + ownerId + ":" + teamId + ":9");

        var allowed = client.authorize(teamId, viewerId, List.of(ownerId));
        assertThat(allowed.viewerAuthorized()).isTrue();
        assertThat(allowed.viewerMembershipVersion()).isEqualTo(4L);
        assertThat(allowed.ownerMembershipVersions()).containsEntry(ownerId, 9L);

        var denied = client.authorize(UUID.randomUUID(), viewerId, List.of(ownerId));
        assertThat(denied.viewerAuthorized()).isFalse();
        assertThat(denied.ownerMembershipVersions()).isEmpty();
    }

    @Test
    void demoMembershipConfigurationIncludesManagerButNotAdmin() {
        UUID teamId = UUID.fromString("20000000-0000-4000-8000-000000000001");
        UUID employeeId = UUID.fromString("10000000-0000-4000-8000-000000000001");
        UUID managerId = UUID.fromString("10000000-0000-4000-8000-000000000006");
        UUID adminId = UUID.fromString("10000000-0000-4000-8000-000000000007");
        LocalIdentityAuthorizationClient client = new LocalIdentityAuthorizationClient(
                employeeId + ":" + teamId + ":1," + managerId + ":" + teamId + ":1");

        var managerCanViewMemberShare = client.authorize(teamId, managerId, List.of(employeeId));
        assertThat(managerCanViewMemberShare.viewerAuthorized()).isTrue();
        assertThat(managerCanViewMemberShare.ownerMembershipVersions()).containsEntry(employeeId, 1L);

        var adminCannotView = client.authorize(teamId, adminId, List.of(employeeId));
        assertThat(adminCannotView.viewerAuthorized()).isFalse();
        assertThat(adminCannotView.ownerMembershipVersions()).isEmpty();
    }

    @Test
    void emptyLocalConfigurationUsesOnlyTheSyntheticDemoTeamMemberships() {
        UUID teamId = UUID.fromString("20000000-0000-4000-8000-000000000001");
        UUID employeeId = UUID.fromString("10000000-0000-4000-8000-000000000001");
        UUID managerId = UUID.fromString("10000000-0000-4000-8000-000000000006");
        UUID adminId = UUID.fromString("10000000-0000-4000-8000-000000000007");
        LocalIdentityAuthorizationClient client = new LocalIdentityAuthorizationClient("");

        assertThat(client.authorize(teamId, managerId, List.of(employeeId)).viewerAuthorized()).isTrue();
        var deniedAdmin = client.authorize(teamId, adminId, List.of(employeeId));
        assertThat(deniedAdmin.viewerAuthorized()).isFalse();
        assertThat(deniedAdmin.ownerMembershipVersions()).isEmpty();
    }
}