package com.carrental.gateway.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

@Component
public class JwtService {

    private final SecretKey signingKey;
    private final long expirationSeconds;
    private final boolean authEnabled;

    public JwtService(@Value("${app.security.auth-enabled:false}") boolean authEnabled,
                      @Value("${app.security.jwt-secret:}") String jwtSecret,
                      @Value("${app.security.jwt-expiration-seconds:28800}") long expirationSeconds) {
        this.authEnabled = authEnabled;
        this.expirationSeconds = expirationSeconds;
        if (authEnabled) {
            if (jwtSecret == null || jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
                throw new IllegalStateException("JWT_SECRET must be set and at least 32 bytes long when authentication is enabled.");
            }
            this.signingKey = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        } else {
            // Safe placeholder only when auth is explicitly disabled in local dev
            this.signingKey = null;
        }
    }

    public boolean isAuthEnabled() {
        return authEnabled;
    }

    public long getExpirationSeconds() {
        return expirationSeconds;
    }

    public String generateToken(String username) {
        if (!authEnabled || signingKey == null) {
            throw new IllegalStateException("Authentication is not enabled.");
        }
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(username)
                .claim("role", "OWNER")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(expirationSeconds)))
                .signWith(signingKey)
                .compact();
    }

    public String validateAndExtractUsername(String token) {
        if (!authEnabled || signingKey == null || token == null || token.isBlank()) {
            return null;
        }
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return claims.getSubject();
        } catch (Exception ex) {
            return null;
        }
    }
}
