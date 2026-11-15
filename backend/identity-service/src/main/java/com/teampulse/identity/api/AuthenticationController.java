package com.teampulse.identity.api;

import com.teampulse.identity.service.ApplicationJwtService;
import com.teampulse.identity.service.PasswordAuthenticationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping(path = "/v1/auth", produces = MediaType.APPLICATION_JSON_VALUE)
public class AuthenticationController {

    private final PasswordAuthenticationService authentication;
    private final ApplicationJwtService jwtService;

    public AuthenticationController(PasswordAuthenticationService authentication,
                                    ApplicationJwtService jwtService) {
        this.authentication = authentication;
        this.jwtService = jwtService;
    }

    @PostMapping(path = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        UUID employeeId = authentication.authenticate(request.username(), request.password());
        ApplicationJwtService.IssuedToken issued = jwtService.issue(employeeId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(new LoginResponse(issued.accessToken(), issued.tokenType(), issued.expiresIn(), issued.employeeId()));
    }

    public record LoginResponse(String accessToken, String tokenType, long expiresIn, UUID employeeId) { }
}
