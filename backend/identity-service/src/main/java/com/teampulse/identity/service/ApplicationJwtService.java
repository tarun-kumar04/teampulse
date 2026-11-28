package com.teampulse.identity.service;

import com.teampulse.identity.domain.Employee;
import com.teampulse.identity.domain.Team;
import com.teampulse.identity.domain.TeamMembership;
import com.teampulse.identity.repository.EmployeeRepository;
import com.teampulse.identity.repository.TeamMembershipRepository;
import com.teampulse.identity.repository.TeamRepository;
import com.teampulse.identity.security.ApplicationSigningKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.JwsAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ApplicationJwtService {
    private final JwtEncoder jwtEncoder;
    private final ApplicationSigningKey signingKey;
    private final EmployeeRepository employees;
    private final TeamMembershipRepository memberships;
    private final TeamRepository teams;
    private final Clock clock;
    private final String issuer;
    private final String audience;
    private final long lifetimeSeconds;

    public ApplicationJwtService(JwtEncoder jwtEncoder,
                                 ApplicationSigningKey signingKey,
                                 EmployeeRepository employees,
                                 TeamMembershipRepository memberships,
                                 TeamRepository teams,
                                 Clock clock,
                                 @Value("${teampulse.jwt.issuer:}") String issuer,
                                 @Value("${teampulse.jwt.audience:teampulse-api}") String audience,
                                 @Value("${teampulse.jwt.access-token-lifetime-seconds:900}") long lifetimeSeconds) {
        this.jwtEncoder = jwtEncoder;
        this.signingKey = signingKey;
        this.employees = employees;
        this.memberships = memberships;
        this.teams = teams;
        this.clock = clock;
        this.issuer = issuer;
        this.audience = audience;
        this.lifetimeSeconds = lifetimeSeconds;
    }

    public IssuedToken issue(UUID employeeId) {
        if (lifetimeSeconds < 60) {
            throw new IllegalStateException("teampulse.jwt.access-token-lifetime-seconds must be at least 60.");
        }
        Employee employee = employees.findById(employeeId).filter(Employee::isActive)
                .orElseThrow(IdentityNotFoundException::new);

        List<String> teamIds = memberships.findAllActiveForEmployee(employeeId).stream()
                .map(TeamMembership::getId)
                .map(teamMembershipId -> teamMembershipId.getTeamId())
                .filter(teamId -> teams.findById(teamId).map(Team::isActive).orElse(false))
                .map(UUID::toString)
                .distinct()
                .sorted()
                .toList();

        List<String> roles = employee.getRoles().stream().map(Enum::name).sorted().toList();
        if (roles.isEmpty()) throw new IllegalStateException("Active employee has no roles.");

        Instant now = clock.instant();
        Instant expires = now.plusSeconds(lifetimeSeconds);
        JwsHeader header = JwsHeader.with((JwsAlgorithm) signingKey.algorithm())
                .keyId(signingKey.kid())
                .build();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(employee.getIssuerSubject())
                .audience(List.of(audience))
                .issuedAt(now)
                .notBefore(now)
                .expiresAt(expires)
                .id(UUID.randomUUID().toString())
                .claim("employee_id", employeeId.toString())
                .claim("roles", roles)
                .claim("team_ids", teamIds)
                .build();

        String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(token, "Bearer", lifetimeSeconds, employeeId);
    }

    public record IssuedToken(String accessToken, String tokenType, long expiresIn, UUID employeeId) { }
}
