package com.teampulse.eventtracking;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.teampulse.eventtracking.api.ActivityController;
import com.teampulse.eventtracking.api.ActivityResponses.History;
import com.teampulse.eventtracking.api.ActivityResponses.Activity;
import com.teampulse.eventtracking.security.JwtSecurityConfiguration;
import com.teampulse.eventtracking.security.SecurityProblemSupport;
import com.teampulse.eventtracking.service.ActivityService;
import com.teampulse.eventtracking.web.WebConfiguration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ActivityController.class)
@Import({JwtSecurityConfiguration.class, SecurityProblemSupport.class, WebConfiguration.class})
@ActiveProfiles("local")
@TestPropertySource(properties = "teampulse.jwt.local-secret=" + TestTokens.SECRET)
class ActivitySecurityWebTest {
    @Autowired MockMvc mvc;
    @MockitoBean ActivityService service;

    @Test
    void realDecoderRejectsMissingInvalidAndExpiredTokens() throws Exception {
        String id = UUID.randomUUID().toString();
        mvc.perform(get("/v1/me/activity-completions")).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(header().string("Cache-Control", "private, no-store"));
        for (String token : List.of(
                TestTokens.token(id, List.of("EMPLOYEE"), "wrong-issuer", "teampulse-api", Instant.now().plusSeconds(300), TestTokens.SECRET),
                TestTokens.token(id, List.of("EMPLOYEE"), TestTokens.ISSUER, "wrong-audience", Instant.now().plusSeconds(300), TestTokens.SECRET),
                TestTokens.token(id, List.of("EMPLOYEE"), TestTokens.ISSUER, "teampulse-api", Instant.now().minusSeconds(60), TestTokens.SECRET),
                TestTokens.token("not-a-uuid", List.of("EMPLOYEE"), TestTokens.ISSUER, "teampulse-api", Instant.now().plusSeconds(300), TestTokens.SECRET),
                TestTokens.token(id, List.of("OTHER"), TestTokens.ISSUER, "teampulse-api", Instant.now().plusSeconds(300), TestTokens.SECRET),
                TestTokens.token(id, List.of("EMPLOYEE"), TestTokens.ISSUER, "teampulse-api", Instant.now().plusSeconds(300), "wrong-signature-secret-at-least-32-bytes"))) {
            mvc.perform(get("/v1/me/activity-completions").header("Authorization", "Bearer " + token))
                    .andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(service);
    }

    @Test
    void rolesAndSelfIdentityAreEnforced() throws Exception {
        UUID employee = UUID.randomUUID();
        when(service.history(employee, 50, 0)).thenReturn(new History(List.of(), 50, 0));
        mvc.perform(get("/v1/me/activity-completions").header("Authorization", "Bearer " + TestTokens.token(employee, "EMPLOYEE")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty())
                .andExpect(header().string("Cache-Control", "no-store, private"));
        mvc.perform(get("/v1/me/activity-completions").header("Authorization", "Bearer " + TestTokens.token(employee, "MANAGER")))
                .andExpect(status().isOk());
        mvc.perform(get("/v1/me/activity-completions").header("Authorization", "Bearer " + TestTokens.token(employee, "ADMIN")))
                .andExpect(status().isForbidden());
        verify(service, times(2)).history(employee, 50, 0);
    }

    @Test
    void rejectsSpoofedFieldsMalformedBodiesAndUnsupportedQueries() throws Exception {
        String token = TestTokens.token(UUID.randomUUID(), "EMPLOYEE");
        String body = "{\"activityType\":\"WALKING\",\"completionTime\":\"2026-01-01T00:00:00Z\",\"timeZone\":\"UTC\",\"employeeId\":\"" + UUID.randomUUID() + "\"}";
        mvc.perform(post("/v1/activity-completions").header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/v1/me/activity-completions?employeeId=" + UUID.randomUUID()).header("Authorization", "Bearer " + token))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/v1/me/activity-completions?limit=oops").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/v1/me/streaks?teamId=x").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnprocessableEntity());
        verifyNoInteractions(service);
    }

        @Test
        void correlationHeaderRepresentsCurrentRequestOnReplay() throws Exception {
                UUID employee = UUID.randomUUID();
                UUID requestId = UUID.randomUUID();
                UUID originalId = UUID.randomUUID();
                when(service.complete(eq(employee), any(), eq("key"), eq(requestId)))
                                .thenReturn(new Activity(UUID.randomUUID(), UUID.randomUUID(), originalId, "WALKING",
                                        Instant.parse("2026-01-01T00:00:00Z"), "UTC", java.time.LocalDate.parse("2026-01-01"),
                                        null, null, null, "PRIVATE", Instant.parse("2026-01-01T00:00:00Z")));
                var response = mvc.perform(post("/v1/activity-completions")
                                                .header("Authorization", "Bearer " + TestTokens.token(employee, "EMPLOYEE"))
                                                .header("Idempotency-Key", "key").header("X-Correlation-Id", requestId.toString())
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content("{\"activityType\":\"WALKING\",\"completionTime\":\"2026-01-01T00:00:00Z\",\"timeZone\":\"UTC\"}"))
                                .andExpect(status().isCreated()).andExpect(jsonPath("$.correlationId").value(originalId.toString()))
                                .andReturn().getResponse();
                assertThat(response.getHeaders("X-Correlation-Id")).containsExactly(requestId.toString());
        }
}