package com.teampulse.identity.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

public class CorrelationIdFilter extends OncePerRequestFilter {
    public static final String HEADER = "X-Correlation-Id";
    public static final String ATTRIBUTE = CorrelationIdFilter.class.getName() + ".id";

    public static UUID from(HttpServletRequest request) { return (UUID) request.getAttribute(ATTRIBUTE); }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        UUID correlationId = parse(request.getHeader(HEADER));
        if (correlationId == null) correlationId = UUID.randomUUID();
        request.setAttribute(ATTRIBUTE, correlationId);
        response.setHeader(HEADER, correlationId.toString());
        MDC.put("correlationId", correlationId.toString());
        try { chain.doFilter(request, response); }
        finally { MDC.remove("correlationId"); }
    }

    private UUID parse(String raw) {
        if (raw == null || raw.length() > 36) return null;
        try { return UUID.fromString(raw); }
        catch (IllegalArgumentException ex) { return null; }
    }
}
