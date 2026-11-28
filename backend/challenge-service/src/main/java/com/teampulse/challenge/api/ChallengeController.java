package com.teampulse.challenge.api;

import com.teampulse.challenge.api.ChallengeResponses.BadgeResponse;
import com.teampulse.challenge.api.ChallengeResponses.ChallengeResponse;
import com.teampulse.challenge.api.ChallengeResponses.LeaderboardEntry;
import com.teampulse.challenge.api.ChallengeResponses.ParticipationResponse;
import com.teampulse.challenge.api.ChallengeResponses.TeamProgressResponse;
import com.teampulse.challenge.service.ChallengeDomainService;
import com.teampulse.challenge.service.ChallengeExceptions.InvalidRequest;
import com.teampulse.challenge.web.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.teampulse.challenge.api.UpdateChallengeRequest;
import org.springframework.web.bind.annotation.PatchMapping;

import java.net.URI;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping(path = "/v1", produces = MediaType.APPLICATION_JSON_VALUE)
public class ChallengeController {
    private final ChallengeDomainService service;

    public ChallengeController(ChallengeDomainService service) { this.service = service; }

    @GetMapping("/challenges")
    public ResponseEntity<List<ChallengeResponse>> list(
            @AuthenticationPrincipal Jwt jwt,
            HttpServletRequest request) {

        requireNoQuery(request);

        List<ChallengeResponse> result = roles(jwt).contains("ADMIN")
                ? service.listAllForAdmin()
                : service.list(teamIds(jwt));

        return privateResponse(result);
    }

    @GetMapping("/challenges/{challengeId}")
    public ResponseEntity<ChallengeResponse> get(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID challengeId,
            HttpServletRequest request) {

        requireNoQuery(request);

        ChallengeResponse result = roles(jwt).contains("ADMIN")
                ? service.getForAdmin(challengeId)
                : service.get(challengeId, teamIds(jwt));

        return privateResponse(result);
    }

    @PostMapping(path = "/challenges", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ChallengeResponse> create(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateChallengeRequest body,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest request) {
        ChallengeResponse response = service.create(employeeId(jwt), roles(jwt), teamIds(jwt), body,
                requireIdempotencyKey(idempotencyKey), CorrelationIdFilter.from(request));
        return ResponseEntity.created(URI.create("/v1/challenges/" + response.challengeId()))
                .cacheControl(CacheControl.noStore().cachePrivate()).body(response);
    }

    @PostMapping(path = "/challenges/{challengeId}/participations", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ParticipationResponse> join(@AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID challengeId, @Valid @RequestBody(required = false) JoinChallengeRequest body,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest request) {
        ParticipationResponse response = service.join(employeeId(jwt), teamIds(jwt), challengeId,
                body != null && body.optIn(), requireIdempotencyKey(idempotencyKey), CorrelationIdFilter.from(request));
        return privateResponse(response);
    }

    @DeleteMapping("/challenges/{challengeId}/participations/me")
    public ResponseEntity<ParticipationResponse> leave(@AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID challengeId, @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return privateResponse(service.leave(employeeId(jwt), challengeId, requireIdempotencyKey(idempotencyKey)));
    }

    @GetMapping("/me/challenges")
    public ResponseEntity<List<ParticipationResponse>> mine(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request) {
        requireNoQuery(request);
        return privateResponse(service.mine(employeeId(jwt)));
    }

    @GetMapping("/me/badges")
    public ResponseEntity<List<BadgeResponse>> badges(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request) {
        requireNoQuery(request);
        return privateResponse(service.myBadges(employeeId(jwt)));
    }

    @GetMapping("/challenges/{challengeId}/team-progress")
    public ResponseEntity<TeamProgressResponse> teamProgress(@AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID challengeId, HttpServletRequest request) {
        requireNoQuery(request);
        return privateResponse(service.teamProgress(challengeId, teamIds(jwt), roles(jwt).contains("MANAGER")));
    }

    @GetMapping("/challenges/{challengeId}/leaderboard")
    public ResponseEntity<List<LeaderboardEntry>> leaderboard(@AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID challengeId, HttpServletRequest request) {
        requireNoQuery(request);
        return privateResponse(service.leaderboard(employeeId(jwt), roles(jwt), teamIds(jwt), challengeId));
    }

    private static UUID employeeId(Jwt jwt) {
        try { return UUID.fromString(jwt.getClaimAsString("employee_id")); }
        catch (IllegalArgumentException | NullPointerException exception) { throw new InvalidRequest("Authenticated employee identity is invalid."); }
    }

    private static Set<String> roles(Jwt jwt) {
        List<String> claims = jwt.getClaimAsStringList("roles");
        return claims == null ? Set.of() : Set.copyOf(claims);
    }

    private static Set<UUID> teamIds(Jwt jwt) {
        Object raw = jwt.getClaims().get("team_ids");
        if (!(raw instanceof List<?> values)) return Set.of();
        Set<UUID> result = new HashSet<>();
        for (Object value : values) {
            if (value instanceof String text) {
                try { result.add(UUID.fromString(text)); } catch (IllegalArgumentException ignored) { }
            }
        }
        return Set.copyOf(result);
    }

    private static String requireIdempotencyKey(String key) {
        if (key == null || key.isBlank() || key.length() > 128 || !key.equals(key.trim())) {
            throw new InvalidRequest("Idempotency-Key is required and must be at most 128 characters.");
        }
        return key;
    }

    private static void requireNoQuery(HttpServletRequest request) {
        if (!request.getParameterMap().isEmpty()) throw new InvalidRequest("Query parameters are not supported.");
    }

    private static <T> ResponseEntity<T> privateResponse(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate()).body(body);
    }

    @PatchMapping(
            path = "/challenges/{challengeId}",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<ChallengeResponse> update(
            @PathVariable UUID challengeId,
            @Valid @RequestBody UpdateChallengeRequest body,
            HttpServletRequest request) {

        requireNoQuery(request);
        return privateResponse(service.updateForAdmin(challengeId, body));
    }

    @PostMapping("/challenges/{challengeId}/archive")
    public ResponseEntity<ChallengeResponse> archive(
            @PathVariable UUID challengeId,
            HttpServletRequest request) {

        requireNoQuery(request);
        return privateResponse(service.archiveForAdmin(challengeId));
    }
}
