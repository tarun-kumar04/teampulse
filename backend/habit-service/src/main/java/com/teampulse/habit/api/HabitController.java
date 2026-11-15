package com.teampulse.habit.api;

import com.teampulse.habit.service.BadRequestException;
import com.teampulse.habit.service.CreateHabitResult;
import com.teampulse.habit.service.HabitService;
import com.teampulse.habit.service.SharedHabitService;
import com.teampulse.habit.service.ShareHabitResult;
import com.teampulse.habit.web.CorrelationIdFilter;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping(path = "/v1/habits", produces = MediaType.APPLICATION_JSON_VALUE)
public class HabitController {

    private final HabitService habitService;
    private final SharedHabitService sharedHabitService;

    public HabitController(HabitService habitService, SharedHabitService sharedHabitService) {
        this.habitService = habitService;
        this.sharedHabitService = sharedHabitService;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<HabitResponse> create(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateHabitRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest httpRequest) {
        CreateHabitResult result = habitService.create(employeeId(jwt), request, idempotencyKey,
                CorrelationIdFilter.from(httpRequest));
        return ResponseEntity.created(URI.create(result.location()))
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(result.response());
    }

    @GetMapping
    public ResponseEntity<List<HabitResponse>> list(@AuthenticationPrincipal Jwt jwt,
                                                    HttpServletRequest request) {
        if (!request.getParameterMap().isEmpty()) {
            throw new BadRequestException("Query parameters are not supported for this endpoint.");
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(habitService.list(employeeId(jwt)));
    }

    @GetMapping("/{habitId}")
    public ResponseEntity<HabitResponse> get(@AuthenticationPrincipal Jwt jwt,
                                             @PathVariable UUID habitId) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(habitService.get(employeeId(jwt), habitId));
    }

    @PatchMapping(path = "/{habitId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<HabitResponse> update(@AuthenticationPrincipal Jwt jwt,
                                                @PathVariable UUID habitId,
                                                @Valid @RequestBody PatchHabitRequest request) {
        if (!request.hasChanges()) {
            throw new BadRequestException("PATCH must include at least one supported field.");
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(habitService.update(employeeId(jwt), habitId, request));
    }

    @DeleteMapping("/{habitId}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt,
                                       @PathVariable UUID habitId, HttpServletRequest request) {
        habitService.delete(employeeId(jwt), habitId, CorrelationIdFilter.from(request));
        return ResponseEntity.noContent()
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .build();
    }

    @PutMapping(path = "/{habitId}/shares/{teamId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<com.teampulse.habit.api.HabitShareResponse> share(
            @AuthenticationPrincipal Jwt jwt, @PathVariable UUID habitId, @PathVariable UUID teamId,
            @Valid @RequestBody ShareHabitRequest request, HttpServletRequest httpRequest) {
        requireTeamClaim(jwt, teamId);
        ShareHabitResult result = sharedHabitService.share(employeeId(jwt), habitId, teamId, request,
                CorrelationIdFilter.from(httpRequest));
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(result.response());
    }

    @DeleteMapping("/{habitId}/shares/{teamId}")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal Jwt jwt,
                                       @PathVariable UUID habitId, @PathVariable UUID teamId,
                                       HttpServletRequest request) {
        sharedHabitService.revoke(employeeId(jwt), habitId, teamId, CorrelationIdFilter.from(request));
        return ResponseEntity.noContent()
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .build();
    }

    static void requireTeamClaim(Jwt jwt, UUID teamId) {
        Object rawTeams = jwt.getClaims().get("team_ids");
        if (!(rawTeams instanceof List<?> teamIds)
                || teamIds.stream().noneMatch(value -> teamId.toString().equals(value))) {
            throw new com.teampulse.habit.service.SharedHabitNotFoundException();
        }
    }

    private UUID employeeId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getClaimAsString("employee_id"));
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new BadRequestException("Authenticated employee identity is invalid.");
        }
    }
}
