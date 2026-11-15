package com.teampulse.habit.api;

import com.teampulse.habit.service.BadRequestException;
import com.teampulse.habit.service.SharedHabitService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping(path = "/v1/teams/{teamId}/shared-habits", produces = MediaType.APPLICATION_JSON_VALUE)
public class TeamHabitController {

    private final SharedHabitService sharedHabitService;

    public TeamHabitController(SharedHabitService sharedHabitService) {
        this.sharedHabitService = sharedHabitService;
    }

    @GetMapping
    public ResponseEntity<SharedHabitCollectionResponse> list(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID teamId,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String cursor,
            HttpServletRequest request) {
        for (String parameter : request.getParameterMap().keySet()) {
            if (!parameter.equals("limit") && !parameter.equals("cursor")) {
                throw new BadRequestException("Unsupported query parameter.");
            }
        }
        if (limit < 1 || limit > 100) {
            throw new BadRequestException("limit must be between 1 and 100.");
        }
        HabitController.requireTeamClaim(jwt, teamId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(sharedHabitService.list(employeeId(jwt), teamId, limit, cursor));
    }

    @GetMapping("/{habitId}")
    public ResponseEntity<SharedHabitResponse> get(@AuthenticationPrincipal Jwt jwt,
                                                    @PathVariable UUID teamId,
                                                    @PathVariable UUID habitId) {
        HabitController.requireTeamClaim(jwt, teamId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(sharedHabitService.get(employeeId(jwt), teamId, habitId));
    }

    private UUID employeeId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getClaimAsString("employee_id"));
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new BadRequestException("Authenticated employee identity is invalid.");
        }
    }
}