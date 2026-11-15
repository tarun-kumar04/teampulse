package com.teampulse.identity.api;

import com.teampulse.identity.service.IdentityManagementService;
import com.teampulse.identity.web.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping(path = "/v1/admin", produces = MediaType.APPLICATION_JSON_VALUE)
public class AdminIdentityController {
    private final IdentityManagementService service;

    public AdminIdentityController(IdentityManagementService service) { this.service = service; }

    @GetMapping("/teams")
    public ResponseEntity<java.util.List<IdentityResponses.TeamAdminView>> listTeams() {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(service.listActiveTeamsForAdmin());
    }

    @PostMapping(path = "/employees", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<IdentityResponses.EmployeeAdminView> provision(
            @Valid @RequestBody EmployeeProvisionRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.provisionEmployee(request));
    }

    @PatchMapping(path = "/employees/{employeeId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<IdentityResponses.EmployeeAdminView> updateEmployee(
            @PathVariable UUID employeeId, @Valid @RequestBody EmployeePatchRequest request,
            HttpServletRequest servletRequest) {
        return ResponseEntity.ok().body(service.updateEmployee(employeeId, request,
                CorrelationIdFilter.from(servletRequest)));
    }

    @PostMapping(path = "/teams", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<IdentityResponses.TeamAdminView> createTeam(@Valid @RequestBody CreateTeamRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createTeam(request));
    }

    @PutMapping("/teams/{teamId}/members/{employeeId}")
    public ResponseEntity<IdentityResponses.MembershipView> addMembership(
            @PathVariable UUID teamId, @PathVariable UUID employeeId, HttpServletRequest servletRequest) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(service.setMembership(employeeId, teamId, true, CorrelationIdFilter.from(servletRequest)));
    }

    @DeleteMapping("/teams/{teamId}/members/{employeeId}")
    public ResponseEntity<Void> removeMembership(
            @PathVariable UUID teamId, @PathVariable UUID employeeId, HttpServletRequest servletRequest) {
        service.setMembership(employeeId, teamId, false, CorrelationIdFilter.from(servletRequest));
        return ResponseEntity.noContent().header(HttpHeaders.CACHE_CONTROL, "no-store").build();
    }
}
