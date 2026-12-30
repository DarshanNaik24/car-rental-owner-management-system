package com.carrental.gateway.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ServerWebExchange;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final JwtService jwtService;
    private final LoginRateLimiter rateLimiter;
    private final PasswordEncoder passwordEncoder;
    private final boolean authEnabled;
    private final String ownerUsername;
    private final String ownerPasswordHash;

    public AuthController(JwtService jwtService,
                          LoginRateLimiter rateLimiter,
                          PasswordEncoder passwordEncoder,
                          @Value("${app.security.auth-enabled:false}") boolean authEnabled,
                          @Value("${app.security.owner-username:}") String ownerUsername,
                          @Value("${app.security.owner-password-hash:}") String ownerPasswordHash) {
        this.jwtService = jwtService;
        this.rateLimiter = rateLimiter;
        this.passwordEncoder = passwordEncoder;
        this.authEnabled = authEnabled;
        this.ownerUsername = ownerUsername;
        this.ownerPasswordHash = ownerPasswordHash;
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody LoginRequest request, ServerWebExchange exchange) {
        if (!authEnabled) {
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", "Auth disabled in local profile",
                    "data", Map.of("authEnabled", false, "username", "local-owner"),
                    "timestamp", LocalDateTime.now().toString()
            ));
        }

        String clientIp = resolveClientIp(exchange);
        if (!rateLimiter.isAllowed(clientIp)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of(
                    "success", false,
                    "message", "Too many login attempts. Please wait 1 minute and try again.",
                    "timestamp", LocalDateTime.now().toString()
            ));
        }

        String username = request != null && request.username() != null ? request.username().trim() : "";
        String password = request != null && request.password() != null ? request.password() : "";

        boolean userMatches = MessageDigest.isEqual(
                ownerUsername.getBytes(StandardCharsets.UTF_8),
                username.getBytes(StandardCharsets.UTF_8));
        boolean passMatches = !password.isEmpty() && passwordEncoder.matches(password, ownerPasswordHash);

        System.out.println("========== LOGIN DEBUG ==========");
        System.out.println("Configured username length: " + ownerUsername.length());
        System.out.println("Received username length: " + username.length());
        System.out.println("Username matches: " + userMatches);
        System.out.println("Password received: " + !password.isEmpty());
        System.out.println("Password hash length: " + ownerPasswordHash.length());
        System.out.println("Password matches: " + passMatches);
        System.out.println("=================================");


        if (!userMatches || !passMatches) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                    "success", false,
                    "message", "Invalid username or password.",
                    "timestamp", LocalDateTime.now().toString()
            ));
        }

        rateLimiter.reset(clientIp);
        String token = jwtService.generateToken(ownerUsername);
        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "Login successful",
                "data", Map.of(
                        "token", token,
                        "username", ownerUsername,
                        "expiresIn", jwtService.getExpirationSeconds(),
                        "authEnabled", true
                ),
                "timestamp", LocalDateTime.now().toString()
        ));
    }

    @GetMapping("/me")
    public ResponseEntity<Map<String, Object>> me(Authentication authentication) {
        if (!authEnabled) {
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "data", Map.of("authenticated", true, "authEnabled", false, "username", "local-owner")
            ));
        }
        String username = authentication != null ? authentication.getName() : null;
        return ResponseEntity.ok(Map.of(
                "success", true,
                "data", Map.of("authenticated", username != null, "authEnabled", true, "username", username != null ? username : "")
        ));
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Object>> logout() {
        return ResponseEntity.ok(Map.of("success", true, "message", "Logged out successfully"));
    }

    private String resolveClientIp(ServerWebExchange exchange) {
        String forwarded = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        InetSocketAddress addr = exchange.getRequest().getRemoteAddress();
        return addr != null && addr.getAddress() != null ? addr.getAddress().getHostAddress() : "unknown";
    }

    public record LoginRequest(String username, String password) {}
}
