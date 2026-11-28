package com.teampulse.identity.api;

import com.teampulse.identity.service.IdentityManagementService;
import com.teampulse.identity.service.IdentityBadRequestException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping(path = "/v1/me", produces = MediaType.APPLICATION_JSON_VALUE)
public class IdentityController {
    private final IdentityManagementService service;

    public IdentityController(IdentityManagementService service) { this.service = service; }

    @GetMapping
    public ResponseEntity<IdentityResponses.EmployeeView> me(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(service.currentEmployee(employeeId(jwt)));
    }

    @GetMapping("/teams")
    public ResponseEntity<java.util.List<IdentityResponses.TeamView>> teams(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(service.currentTeams(employeeId(jwt)));
    }

    private UUID employeeId(Jwt jwt) {
        try { return UUID.fromString(jwt.getClaimAsString("employee_id")); }
        catch (RuntimeException exception) { throw new IdentityBadRequestException("Authenticated employee identity is invalid."); }
    }
}
