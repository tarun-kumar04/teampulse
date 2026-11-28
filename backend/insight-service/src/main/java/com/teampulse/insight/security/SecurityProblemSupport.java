package com.teampulse.insight.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class SecurityProblemSupport {
    private final ObjectMapper mapper;
    public SecurityProblemSupport(ObjectMapper mapper) { this.mapper = mapper; }
    public AuthenticationEntryPoint authenticationEntryPoint() {
        return (request, response, exception) -> write(response, request, HttpStatus.UNAUTHORIZED, "Authentication is required.");
    }
    public AccessDeniedHandler accessDeniedHandler() {
        return (request, response, exception) -> write(response, request, HttpStatus.FORBIDDEN, "Access is denied.");
    }
    private void write(HttpServletResponse response, HttpServletRequest request, HttpStatus status, String detail) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setInstance(java.net.URI.create(request.getRequestURI()));
        mapper.writeValue(response.getOutputStream(), problem);
    }
}
