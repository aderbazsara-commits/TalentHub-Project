package com.talenthub.web;

import com.talenthub.model.User;
import com.talenthub.model.UserRepository;
import com.talenthub.service.AuditService;
import com.talenthub.service.TokenRevocationService;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    record Login(String email, String password) {}
    record Refresh(String refresh_token) {}
    record Logout(String refresh_token, String access_token) {}

    private record Attempts(int count, Instant until) {}
    private final Map<String, Attempts> failures = new ConcurrentHashMap<>();
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtEncoder jwtEncoder;
    private final JwtDecoder jwtDecoder;
    private final TokenRevocationService revocation;
    private final AuditService audit;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public AuthController(
            UserRepository users,
            PasswordEncoder encoder,
            JwtEncoder jwtEncoder,
            JwtDecoder jwtDecoder,
            TokenRevocationService revocation,
            AuditService audit,
            org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.users = users;
        this.encoder = encoder;
        this.jwtEncoder = jwtEncoder;
        this.jwtDecoder = jwtDecoder;
        this.revocation = revocation;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    private Map<String, Object> authPayload(User u, boolean withTokens) {
        String companyName = "";
        try {
            companyName = jdbc.queryForObject("SELECT name FROM companies WHERE id=?", String.class, u.getCompanyId());
        } catch (Exception ignored) {}
        var out = new java.util.LinkedHashMap<String, Object>();
        if (withTokens) {
            out.put("access_token", token(u, "access", 900));
            out.put("refresh_token", token(u, "refresh", 604800));
        }
        out.put("user_id", u.getId());
        out.put("email", u.getEmail());
        out.put("role", u.getRole());
        out.put("company_id", u.getCompanyId());
        out.put("company_name", companyName == null ? "" : companyName);
        return out;
    }

    @GetMapping("/me")
    Map<String, Object> me(@org.springframework.security.core.annotation.AuthenticationPrincipal Jwt jwt) {
        if (jwt == null) throw unauthorized();
        User u = users.findById(Integer.valueOf(jwt.getSubject())).orElseThrow(this::unauthorized);
        return authPayload(u, false);
    }

    /** Cinq échecs bloquent le couple adresse et e-mail pendant 15 minutes. */
    @PostMapping("/login")
    Map<String, Object> login(@RequestBody Login body, HttpServletRequest request) {
        String key = request.getRemoteAddr() + "|" + String.valueOf(body.email()).toLowerCase();
        Attempts previous = failures.get(key);
        if (previous != null && previous.until().isBefore(Instant.now())) failures.remove(key);
        else if (previous != null && previous.count() >= 5)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Trop de tentatives. Réessayez dans 15 minutes.");
        var user = users.findByEmail(body.email())
            .filter(u -> body.password() != null && encoder.matches(body.password(), u.getPasswordHash()));
        if (user.isEmpty()) {
            failures.merge(key, new Attempts(1, Instant.now().plusSeconds(900)), (old, one) -> new Attempts(old.count() + 1, one.until()));
            throw unauthorized();
        }
        failures.remove(key);
        User u = user.get();
        audit.record(u.getCompanyId(), u.getId(), "connexion", "user:" + u.getEmail(), null, request.getRemoteAddr());
        return authPayload(u, true);
    }

    @PostMapping("/refresh")
    Map<String, Object> refresh(@RequestBody Refresh body) {
        try {
            Jwt jwt = jwtDecoder.decode(body.refresh_token());
            if (!"refresh".equals(jwt.getClaimAsString("use"))) throw unauthorized();
            // rotation : révoque l'ancien refresh token
            revocation.revoke(jwt.getId(), Integer.valueOf(jwt.getSubject()), jwt.getExpiresAt());
            User u = users.findById(Integer.valueOf(jwt.getSubject())).orElseThrow(this::unauthorized);
            return authPayload(u, true);
        } catch (JwtException e) {
            throw unauthorized();
        }
    }

    @PostMapping("/logout")
    Map<String, Boolean> logout(@RequestBody(required = false) Logout body, HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            tryRevoke(authHeader.substring(7));
        }
        if (body != null) {
            if (body.access_token() != null) tryRevoke(body.access_token());
            if (body.refresh_token() != null) tryRevoke(body.refresh_token());
        }
        return Map.of("ok", true);
    }

    private void tryRevoke(String rawToken) {
        try {
            Jwt jwt = jwtDecoder.decode(rawToken);
            Integer userId = null;
            try { userId = Integer.valueOf(jwt.getSubject()); } catch (NumberFormatException ignored) {}
            revocation.revoke(jwt.getId(), userId, jwt.getExpiresAt());
        } catch (JwtException ignored) {}
    }

    private String token(User user, String use, long seconds) {
        var claims = JwtClaimsSet.builder()
            .id(UUID.randomUUID().toString())
            .subject(user.getId().toString())
            .claim("company", user.getCompanyId())
            .claim("role", user.getRole())
            .claim("use", use)
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(seconds))
            .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Identifiants ou jeton invalides");
    }
}
