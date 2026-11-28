package com.teampulse.insight;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.teampulse.insight.projection.InsightEvent;
import com.teampulse.insight.projection.InsightEventProjector;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InsightApiIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired InsightEventProjector projector;
    @Autowired ObjectMapper mapper;

    @Test
    void emptySelfDatasetIsPrivateAndNoStore() throws Exception {
        UUID employee = UUID.randomUUID();
        mvc.perform(get("/v1/me/insights").with(token(employee, "EMPLOYEE", List.of())))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.activities.items").isEmpty())
                .andExpect(jsonPath("$.activityTrend").isEmpty());
    }

    @Test
    void selfInsightsAggregateFilterAndPaginateOnlyTheAuthenticatedEmployee() throws Exception {
        UUID employee = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        Instant now = Instant.now().minusSeconds(90);
        projectActivity(employee, "WALKING", now);
        projectActivity(employee, "RUNNING", now.plusSeconds(10));
        projectActivity(other, "WALKING", now.plusSeconds(20));
        mvc.perform(get("/v1/me/insights").param("activityType", "WALKING").param("limit", "1")
                        .with(token(employee, "EMPLOYEE", List.of())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.activities.items.length()").value(1))
                .andExpect(jsonPath("$.activities.items[0].activityType").value("WALKING"))
                .andExpect(jsonPath("$.activities.hasMore").value(false))
                .andExpect(jsonPath("$.activityTrend[0].completions").value(1));
    }

    @Test
    void managerSeesNoMemberRowsAndFourPersonCohortIsSuppressed() throws Exception {
        UUID team = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        Instant now = Instant.now();
        for (int i = 0; i < 4; i++) projectProgress(team, challenge, UUID.randomUUID(), i + 1, now);
        mvc.perform(get("/v1/teams/{team}/insights", team).with(token(UUID.randomUUID(), "MANAGER", List.of(team.toString()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.suppressed").value(true))
                .andExpect(jsonPath("$.participantCount").doesNotExist()).andExpect(jsonPath("$.metrics").isEmpty())
                .andExpect(jsonPath("$.items").doesNotExist());
    }

    @Test
    void managerReceivesOnlyAggregateAfterFiveDistinctParticipants() throws Exception {
        UUID team = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        Instant now = Instant.now();
        for (int i = 0; i < 5; i++) projectProgress(team, challenge, UUID.randomUUID(), (i + 1) * 2, now);
        mvc.perform(get("/v1/teams/{team}/insights", team).with(token(UUID.randomUUID(), "MANAGER", List.of(team.toString()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.suppressed").value(false))
                .andExpect(jsonPath("$.participantCount").value(5))
                .andExpect(jsonPath("$.metrics.averageProgress").value(6.0))
                .andExpect(jsonPath("$.employeeId").doesNotExist());
    }

    @Test
    void teamAnalyticsRequireManagerRoleAndClaimedTeam() throws Exception {
        UUID team = UUID.randomUUID();
        mvc.perform(get("/v1/teams/{team}/insights", team).with(token(UUID.randomUUID(), "EMPLOYEE", List.of(team.toString()))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/v1/teams/{team}/insights", team).with(token(UUID.randomUUID(), "MANAGER", List.of(UUID.randomUUID().toString()))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/v1/teams/{team}/insights", team).with(token(UUID.randomUUID(), "ADMIN", List.of(team.toString()))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/v1/me/insights").with(token(UUID.randomUUID(), "ADMIN", List.of())))
                .andExpect(status().isForbidden());
    }

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        mvc.perform(get("/v1/me/insights")).andExpect(status().isUnauthorized());
    }

    @Test
    void invalidTimeWindowIsRejected() throws Exception {
        mvc.perform(get("/v1/me/insights").param("from", "2025-01-02T00:00:00Z")
                        .param("to", "2025-01-01T00:00:00Z").with(token(UUID.randomUUID(), "EMPLOYEE", List.of())))
                .andExpect(status().isUnprocessableEntity());
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor token(UUID employee, String role, List<String> teams) {
        return jwt().jwt(jwt -> jwt.claim("employee_id", employee.toString()).claim("roles", List.of(role))
                        .claim("team_ids", teams).subject(employee.toString()))
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    private void projectActivity(UUID employee, String activity, Instant at) throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID completionId = UUID.randomUUID();
        var detail = mapper.readTree("""
                {"eventId":"%s","eventVersion":1,"correlationId":"%s","occurredAt":"%s",
                 "aggregateId":"%s","aggregateVersion":1,"completionId":"%s","employeeId":"%s",
                 "activityType":"%s","completionTime":"%s","sharingScope":"PRIVATE"}
                """.formatted(eventId, UUID.randomUUID(), at, completionId, completionId, employee, activity, at));
        projector.process(new InsightEvent("com.teampulse.eventtracking", "ActivityCompleted.v1", detail));
    }

    private void projectProgress(UUID team, UUID challenge, UUID employee, double progress, Instant at) throws Exception {
        UUID eventId = UUID.randomUUID();
        var detail = mapper.readTree("""
                {"eventId":"%s","eventVersion":1,"correlationId":"%s","occurredAt":"%s",
                 "aggregateId":"%s:%s","aggregateVersion":1,"challengeId":"%s","teamId":"%s",
                 "participantEmployeeId":"%s","progressValue":%s,"progressUnit":"POINTS","updatedAt":"%s"}
                """.formatted(eventId, UUID.randomUUID(), at, challenge, employee, challenge, team, employee, progress, at));
        projector.process(new InsightEvent("com.teampulse.challenge", "ChallengeProgressUpdated.v1", detail));
    }
}
