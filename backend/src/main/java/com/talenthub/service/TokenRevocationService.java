package com.talenthub.service;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Révocation des jetons JWT (jti). Utilise la base PostgreSQL avec un cache mémoire local.
 */
@Service
public class TokenRevocationService {
    private final JdbcTemplate jdbc;
    private final Map<String, Instant> cache = new ConcurrentHashMap<>();

    public TokenRevocationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void revoke(String jti, Integer userId, Instant expiresAt) {
        if (jti == null || jti.isBlank()) return;
        Instant exp = expiresAt != null ? expiresAt : Instant.now().plusSeconds(86_400);
        cache.put(jti, exp);
        jdbc.update(
            "INSERT INTO revoked_tokens(jti, user_id, expires_at) VALUES (?,?,?) ON CONFLICT (jti) DO NOTHING",
            jti, userId, java.sql.Timestamp.from(exp));
    }

    public boolean isRevoked(String jti) {
        if (jti == null || jti.isBlank()) return false;
        Instant cached = cache.get(jti);
        if (cached != null) {
            if (cached.isAfter(Instant.now())) return true;
            cache.remove(jti);
        }
        Integer count = jdbc.queryForObject(
            "SELECT count(*) FROM revoked_tokens WHERE jti=? AND expires_at > now()",
            Integer.class, jti);
        if (count != null && count > 0) {
            cache.put(jti, Instant.now().plusSeconds(300));
            return true;
        }
        return false;
    }

    public int purgeExpired() {
        cache.entrySet().removeIf(e -> e.getValue().isBefore(Instant.now()));
        return jdbc.update("DELETE FROM revoked_tokens WHERE expires_at <= now()");
    }
}
