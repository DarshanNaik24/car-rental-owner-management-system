package com.carrental.common.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Protects microservice endpoints from direct public access on Render.
 * Active only when INTERNAL_SERVICE_TOKEN is configured (production profile).
 * Local development continues working seamlessly when the token is unset/blank.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class InternalAuthFilter extends OncePerRequestFilter {

    public static final String HEADER_NAME = "X-Internal-Token";

    @Value("${app.security.internal-token:}")
    private String internalToken;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (internalToken == null || internalToken.isBlank()) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = request.getRequestURI();
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())
                || path.endsWith("/health")
                || path.contains("/uploads/")) {
            filterChain.doFilter(request, response);
            return;
        }

        String provided = request.getHeader(HEADER_NAME);
        System.out.println("FLEET INTERNAL TOKEN DEBUG");

System.out.println("Expected token length: "
        + internalToken.length());

System.out.println("Received token present: "
        + (provided != null));

System.out.println("Received token length: "
        + (provided == null ? 0 : provided.length()));

System.out.println("Tokens match: "
        + (provided != null && MessageDigest.isEqual(
                internalToken.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8))));
        
        if (provided == null || !MessageDigest.isEqual(
                internalToken.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8))) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json");
            response.getWriter().write("{\"success\":false,\"message\":\"Direct access forbidden. Use API Gateway.\",\"data\":null}");
            return;
        }

        filterChain.doFilter(request, response);
    }
}
