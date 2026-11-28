package com.teampulse.identity.api;

import com.teampulse.identity.service.MembershipAuthorizationService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/internal/v1/team-membership", produces = MediaType.APPLICATION_JSON_VALUE)
public class InternalMembershipAuthorizationController {
    private final MembershipAuthorizationService service;

    public InternalMembershipAuthorizationController(MembershipAuthorizationService service) {
        this.service = service;
    }

    @PostMapping(path = "/authorize", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TeamMembershipAuthorizationResponse> authorize(
            @Valid @RequestBody TeamMembershipAuthorizationRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.authorize(request));
    }
}
