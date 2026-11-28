package com.teampulse.insight.api;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

@RestController
public class InsightController {
    private static final long MAX_RANGE_DAYS = 365;
    private final InsightReadService reads;
    private final Clock clock;

    public InsightController(InsightReadService reads, Clock clock) {
        this.reads = reads;
        this.clock = clock;
    }

    @GetMapping("/v1/me/insights")
    public ResponseEntity<EmployeeInsightResponse> employee(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String activityType,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        UUID employeeId = employeeId(jwt);
        Instant now = clock.instant();
        Instant end = parseInstant(to, "to", now);
        Instant start = parseInstant(from, "from", end.minusSeconds(30L * 24 * 60 * 60));
        if (start.isBefore(Instant.EPOCH) || !start.isBefore(end) || end.isAfter(now)
                || start.isBefore(end.minusSeconds(MAX_RANGE_DAYS * 24 * 60 * 60))) {
            throw new ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,
                    "The requested time range must be ordered, not future-dated, and no longer than 365 days.");
        }
        if (!InsightReadService.validActivityType(activityType)) {
            throw new ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY, "Unsupported activityType filter.");
        }
        if (limit < 1 || limit > 100 || offset < 0 || offset > 100_000) {
            throw new ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY, "Pagination is outside the supported range.");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate())
                .body(reads.employee(employeeId, start, end, activityType, limit, offset));
    }

    @GetMapping("/v1/teams/{teamId}/insights")
    public ResponseEntity<TeamInsightResponse> team(@AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID teamId, @RequestParam(defaultValue = "CURRENT_MONTH") String period) {
        UUID employeeId = employeeId(jwt);
        List<String> teamIds = jwt.getClaimAsStringList("team_ids");
        if (teamIds == null || !teamIds.contains(teamId.toString())) {
            throw new ApiException(org.springframework.http.HttpStatus.FORBIDDEN, "Team access is not available.");
        }
        YearMonth month = YearMonth.now(clock.withZone(ZoneOffset.UTC));
        if ("PREVIOUS_MONTH".equals(period)) month = month.minusMonths(1);
        else if (!"CURRENT_MONTH".equals(period)) {
            throw new ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,
                    "period must be CURRENT_MONTH or PREVIOUS_MONTH.");
        }
        Instant start = month.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant end = month.plusMonths(1).atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate())
                .body(reads.team(teamId, start, end));
    }

    private static UUID employeeId(Jwt jwt) {
        try { return UUID.fromString(jwt.getClaimAsString("employee_id")); }
        catch (RuntimeException ex) { throw new ApiException(org.springframework.http.HttpStatus.UNAUTHORIZED, "Invalid employee identity."); }
    }

    private static Instant parseInstant(String value, String name, Instant defaultValue) {
        if (value == null) return defaultValue;
        try { return Instant.parse(value); }
        catch (DateTimeParseException ex) {
            throw new ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY, name + " must be an ISO-8601 UTC instant.");
        }
    }
}
