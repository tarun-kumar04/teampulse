package com.teampulse.habit;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.teampulse.habit.api.HabitController;
import com.teampulse.habit.api.HabitResponse;
import com.teampulse.habit.service.ShareHabitResult;
import com.teampulse.habit.api.TeamHabitController;
import com.teampulse.habit.security.JwtSecurityConfiguration;
import com.teampulse.habit.security.SecurityProblemSupport;
import com.teampulse.habit.service.HabitNotFoundException;
import com.teampulse.habit.service.HabitService;
import com.teampulse.habit.service.SharedHabitService;
import com.teampulse.habit.web.WebConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({HabitController.class, TeamHabitController.class})
@Import({JwtSecurityConfiguration.class, SecurityProblemSupport.class,
        com.teampulse.habit.api.ApiExceptionHandler.class, WebConfiguration.class})
@ActiveProfiles("local")
class HabitControllerSecurityTest {

    private static final String SECRET = "test-only-hs256-secret-at-least-32-bytes-long";
    private static final String ISSUER = "http://teampulse.local/issuer";
    private static final String AUDIENCE = "teampulse-api";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private HabitService habitService;

    @MockitoBean
    private SharedHabitService sharedHabitService;

    @Test
    void rejectsRequestWithoutToken() throws Exception {
        mockMvc.perform(get("/v1/habits"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void permitsOptionsPreflightBeforeHabitRoleMatcher() throws Exception {
        mockMvc.perform(options("/v1/habits"))
                .andExpect(status().isOk());
    }

    @Test
    void validatesSignedJwtAndUsesTokenEmployeeForCollection() throws Exception {
        UUID employeeId = UUID.randomUUID();
        when(habitService.list(employeeId)).thenReturn(List.of());

        mockMvc.perform(get("/v1/habits").header("Authorization", "Bearer " + token(employeeId)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(jsonPath("$").isArray());
        verify(habitService).list(employeeId);
    }

    @Test
    void rejectsUnsupportedCollectionQueryParameters() throws Exception {
        mockMvc.perform(get("/v1/habits")
                        .queryParam("ownerId", UUID.randomUUID().toString())
                        .header("Authorization", "Bearer " + token(UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void inaccessibleHabitUsesNonDisclosingNotFound() throws Exception {
        UUID caller = UUID.randomUUID();
        UUID habitId = UUID.randomUUID();
        when(habitService.get(caller, habitId)).thenThrow(new HabitNotFoundException());

        mockMvc.perform(get("/v1/habits/{habitId}", habitId)
                        .header("Authorization", "Bearer " + token(caller)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Habit not found."))
                .andExpect(header().string("Cache-Control", "private, no-store"));
    }

    @Test
    void rejectsJwtWithBadSignature() throws Exception {
        String invalidSignatureToken = token(UUID.randomUUID(), "another-test-secret-that-is-over-32-bytes");
        mockMvc.perform(get("/v1/habits").header("Authorization", "Bearer " + invalidSignatureToken))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void teamReadsAllowEmployeeAndManagerButNotAdmin() throws Exception {
        UUID teamId = UUID.randomUUID();
        UUID employeeId = UUID.randomUUID();
        UUID habitId = UUID.randomUUID();
        when(sharedHabitService.get(employeeId, teamId, habitId)).thenReturn(null);
        mockMvc.perform(get("/v1/teams/{teamId}/shared-habits/{habitId}", teamId, habitId)
                .header("Authorization", "Bearer " + token(employeeId, List.of("EMPLOYEE"), teamId)))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "private, no-store"));

        UUID managerId = UUID.randomUUID();
        when(sharedHabitService.get(managerId, teamId, habitId)).thenReturn(null);
        mockMvc.perform(get("/v1/teams/{teamId}/shared-habits/{habitId}", teamId, habitId)
                .header("Authorization", "Bearer " + token(managerId, List.of("MANAGER"), teamId)))
            .andExpect(status().isOk());

        when(sharedHabitService.share(any(UUID.class), any(UUID.class), any(UUID.class),
            any(com.teampulse.habit.api.ShareHabitRequest.class), any(UUID.class)))
            .thenReturn(new ShareHabitResult(null, true));

        mockMvc.perform(get("/v1/teams/{teamId}/shared-habits/{habitId}", teamId, habitId)
                        .header("Authorization", "Bearer " + token(UUID.randomUUID(), List.of("ADMIN"), teamId)))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/v1/habits/{habitId}/shares/{teamId}", habitId, teamId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sharedFields\":[\"TITLE\"]}")
                .header("Authorization", "Bearer " + token(managerId, List.of("MANAGER"), teamId)))
            .andExpect(status().isCreated());
        mockMvc.perform(delete("/v1/habits/{habitId}/shares/{teamId}", habitId, teamId)
                .header("Authorization", "Bearer " + token(managerId, List.of("MANAGER"), teamId)))
            .andExpect(status().isNoContent());
    }

    private String token(UUID employeeId) {
        return token(employeeId, SECRET);
    }

    private String token(UUID employeeId, String signingSecret) {
        return token(employeeId, List.of("EMPLOYEE"), signingSecret, null);
    }

    private String token(UUID employeeId, List<String> roles, UUID teamId) {
        return token(employeeId, roles, SECRET, teamId);
    }

    private String token(UUID employeeId, List<String> roles, String signingSecret, UUID teamId) {
        OctetSequenceKey key = new OctetSequenceKey.Builder(signingSecret.getBytes(StandardCharsets.UTF_8))
                .keyID("mvc-test-key")
                .algorithm(JWSAlgorithm.HS256)
                .build();
        JWKSource<SecurityContext> source = (selector, context) -> selector.select(new JWKSet(key));
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(source);
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject("synthetic:" + employeeId)
                .audience(List.of(AUDIENCE))
                .issuedAt(now.minusSeconds(1))
                .notBefore(now.minusSeconds(2))
                .expiresAt(now.plusSeconds(60))
                .claim("employee_id", employeeId.toString())
                .claim("roles", roles);
        if (teamId != null) {
            claims.claim("team_ids", List.of(teamId.toString()));
        }
        JwtClaimsSet builtClaims = claims.build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).keyId("mvc-test-key").build();
        return encoder.encode(JwtEncoderParameters.from(header, builtClaims)).getTokenValue();
    }
}
