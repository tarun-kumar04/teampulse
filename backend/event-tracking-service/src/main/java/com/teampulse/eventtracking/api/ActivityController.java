package com.teampulse.eventtracking.api;

import com.teampulse.eventtracking.api.ActivityResponses.Activity;
import com.teampulse.eventtracking.api.ActivityResponses.History;
import com.teampulse.eventtracking.api.ActivityResponses.Streak;
import com.teampulse.eventtracking.service.ActivityExceptions.Forbidden;
import com.teampulse.eventtracking.service.ActivityService;
import com.teampulse.eventtracking.web.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1")
public class ActivityController {
    private final ActivityService service;
    public ActivityController(ActivityService service) { this.service = service; }

    @PostMapping(path = "/activity-completions", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Activity> complete(@AuthenticationPrincipal Jwt jwt, @RequestBody ActivityRequest body,
            @RequestHeader(name = "Idempotency-Key", required = false) String key, HttpServletRequest request) {
        requireNoQuery(request);
        UUID correlationId = CorrelationIdFilter.from(request);
        if (correlationId == null) correlationId = UUID.randomUUID();
        Activity activity = service.complete(employeeId(jwt), body, key, correlationId);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore().cachePrivate())
            .body(activity);
    }

    @GetMapping("/me/activity-completions")
    public ResponseEntity<History> history(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "50") int limit, @RequestParam(defaultValue = "0") int offset,
            HttpServletRequest request) {
        for (String name : request.getParameterMap().keySet()) {
            if (!name.equals("limit") && !name.equals("offset")) {
                throw new com.teampulse.eventtracking.service.ActivityExceptions.InvalidRequest("Unsupported query parameter.");
            }
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate())
                .body(service.history(employeeId(jwt), limit, offset));
    }

    @GetMapping("/me/streaks")
    public ResponseEntity<Streak> streak(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request) {
        requireNoQuery(request);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate()).body(service.streak(employeeId(jwt)));
    }

    private static UUID employeeId(Jwt jwt) {
        if (jwt == null) throw new Forbidden();
        List<String> roles = jwt.getClaimAsStringList("roles");
        if (roles == null || (!roles.contains("EMPLOYEE") && !roles.contains("MANAGER"))) throw new Forbidden();
        try { return UUID.fromString(jwt.getClaimAsString("employee_id")); }
        catch (IllegalArgumentException | NullPointerException ex) { throw new Forbidden(); }
    }

    private static void requireNoQuery(HttpServletRequest request) {
        if (!request.getParameterMap().isEmpty()) {
            throw new com.teampulse.eventtracking.service.ActivityExceptions.InvalidRequest("Unsupported query parameter.");
        }
    }
}