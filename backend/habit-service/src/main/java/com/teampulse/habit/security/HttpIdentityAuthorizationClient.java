package com.teampulse.habit.security;

import org.springframework.context.annotation.Profile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;
import java.net.URI;
import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
@Profile("prod | production | staging | (!local & !test)")
public class HttpIdentityAuthorizationClient implements IdentityAuthorizationClient {

    private final RestClient restClient;
    private final String baseUrl;
    private final String workloadToken;

    @Autowired
    public HttpIdentityAuthorizationClient(RestClient.Builder builder,
                                           org.springframework.core.env.Environment environment) {
        this.baseUrl = environment.getProperty("teampulse.identity.base-url", "");
        this.workloadToken = environment.getProperty("TEAM_PULSE_IDENTITY_WORKLOAD_TOKEN", "");
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(3));
        this.restClient = builder.requestFactory(requestFactory).build();
    }

    public HttpIdentityAuthorizationClient(RestClient restClient, String baseUrl, String workloadToken) {
        this.restClient = restClient;
        this.baseUrl = baseUrl;
        this.workloadToken = workloadToken;
    }

    @Override
    public IdentityAuthorizationResult authorize(UUID teamId, UUID viewerEmployeeId,
                                                 Collection<UUID> ownerEmployeeIds) {
        if (baseUrl.isBlank() || workloadToken.isBlank() || !baseUrl.startsWith("https://")) {
            throw new IdentityUnavailableException();
        }
        Set<UUID> requestedOwners = ownerEmployeeIds.stream().distinct().collect(Collectors.toUnmodifiableSet());
        try {
            AuthorizationResponse response = restClient.post()
                    .uri(URI.create(baseUrl.replaceAll("/$", "") + "/internal/v1/team-membership/authorize"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(workloadToken))
                    .body(new AuthorizationRequest(teamId, viewerEmployeeId, requestedOwners))
                    .retrieve()
                    .body(AuthorizationResponse.class);
            if (response == null || response.viewerAuthorized() == null) {
                throw new IdentityUnavailableException();
            }
            if (!response.viewerAuthorized()) {
                if (response.viewerMembershipVersion() != null || response.ownerMembershipVersions() == null
                        || !response.ownerMembershipVersions().isEmpty()
                        || response.ownerLifecycleGenerations() == null
                        || !response.ownerLifecycleGenerations().isEmpty()) {
                    throw new IdentityUnavailableException();
                }
                return new IdentityAuthorizationResult(false, null, Map.of());
            }
            if (response.viewerMembershipVersion() == null || response.ownerMembershipVersions() == null
                    || response.ownerLifecycleGenerations() == null) {
                throw new IdentityUnavailableException();
            }
            Map<UUID, Long> ownerVersions = new HashMap<>();
            for (Map.Entry<String, Long> entry : response.ownerMembershipVersions().entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null || entry.getValue() < 0) {
                    throw new IdentityUnavailableException();
                }
                UUID ownerId = UUID.fromString(entry.getKey());
                if (!requestedOwners.contains(ownerId)) {
                    throw new IdentityUnavailableException();
                }
                ownerVersions.put(ownerId, entry.getValue());
            }
            Map<UUID, Long> ownerGenerations = new HashMap<>();
            for (Map.Entry<String, Long> entry : response.ownerLifecycleGenerations().entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null || entry.getValue() <= 0) {
                    throw new IdentityUnavailableException();
                }
                UUID ownerId = UUID.fromString(entry.getKey());
                if (!requestedOwners.contains(ownerId)) {
                    throw new IdentityUnavailableException();
                }
                ownerGenerations.put(ownerId, entry.getValue());
            }
            if (!ownerGenerations.keySet().equals(ownerVersions.keySet())) {
                throw new IdentityUnavailableException();
            }
            if (response.viewerMembershipVersion() < 0) {
                throw new IdentityUnavailableException();
            }
            return new IdentityAuthorizationResult(true, response.viewerMembershipVersion(), Map.copyOf(ownerVersions),
                    Map.copyOf(ownerGenerations));
        } catch (RestClientException | IllegalArgumentException exception) {
            throw new IdentityUnavailableException(exception);
        }
    }

    private record AuthorizationRequest(UUID teamId, UUID viewerEmployeeId, Set<UUID> ownerEmployeeIds) { }

    private record AuthorizationResponse(Boolean viewerAuthorized, Long viewerMembershipVersion,
                                         Map<String, Long> ownerMembershipVersions,
                                         Map<String, Long> ownerLifecycleGenerations) { }
}