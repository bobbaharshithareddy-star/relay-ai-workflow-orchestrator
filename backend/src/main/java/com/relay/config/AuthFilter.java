package com.relay.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Demo-grade platform authentication: every API call needs {@code Authorization: Bearer <token>}.
 * Webhooks are exempt (they are authenticated by the per-workflow X-Relay-Secret instead),
 * as are health checks and CORS pre-flight requests.
 */
@Component
@Order(1)
public class AuthFilter extends OncePerRequestFilter {

    private final RelayProperties props;

    public AuthFilter(RelayProperties props) {
        this.props = props;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return "OPTIONS".equalsIgnoreCase(request.getMethod())
                || path.startsWith("/hooks/")
                || path.equals("/health")
                || path.startsWith("/actuator")
                || path.startsWith("/h2-console")
                || path.equals("/") || path.equals("/favicon.ico");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        String expected = "Bearer " + props.apiToken();
        if (header == null || !MessageDigest.isEqual(header.getBytes(StandardCharsets.UTF_8),
                expected.getBytes(StandardCharsets.UTF_8))) {
            response.setStatus(401);
            response.setContentType("application/json");
            response.getWriter().write("{\"error\":{\"message\":\"Missing or invalid platform token. Send 'Authorization: Bearer <token>'.\",\"code\":\"unauthorized\"}}");
            return;
        }
        chain.doFilter(request, response);
    }
}
