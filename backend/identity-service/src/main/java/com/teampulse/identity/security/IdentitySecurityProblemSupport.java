package com.teampulse.identity.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;

@Component
public class IdentitySecurityProblemSupport {
    private final ObjectMapper objectMapper;
    public IdentitySecurityProblemSupport(ObjectMapper objectMapper) { this.objectMapper = objectMapper; }

    public AuthenticationEntryPoint entryPoint() {
        return (request, response, ex) -> write(response, request.getRequestURI(), HttpStatus.UNAUTHORIZED,
                "Authentication is required or invalid.");
    }

    public AccessDeniedHandler deniedHandler() {
        return (request, response, ex) -> write(response, request.getRequestURI(), HttpStatus.FORBIDDEN,
                "Access is denied.");
    }

    private void write(HttpServletResponse response, String path, HttpStatus status, String detail) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("about:blank"));
        problem.setTitle(status.getReasonPhrase());
        problem.setInstance(URI.create(path));
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), problem);
    }
}
