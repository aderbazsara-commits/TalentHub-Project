package com.talenthub.web;

import com.talenthub.service.AuditService;
import com.talenthub.service.RetentionJob;
import com.talenthub.service.TenantDb;
import com.talenthub.service.TokenRevocationService;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Droits du candidat, exercés avec son lien de suivi personnel (effacement avec confirmation explicite). */
@RestController
@RequestMapping("/api/v1/tracking")
public class CandidateRightsController {
    private final TenantDb tenant;
    private final JwtDecoder decoder;
    private final RetentionJob retention;
    private final AuditService audit;
    private final TokenRevocationService revocation;

    public CandidateRightsController(
            TenantDb tenant,
            JwtDecoder decoder,
            RetentionJob retention,
            AuditService audit,
            TokenRevocationService revocation) {
        this.tenant = tenant;
        this.decoder = decoder;
        this.retention = retention;
        this.audit = audit;
        this.revocation = revocation;
    }

    @PostMapping("/export")
    Map<String, Object> export(@RequestBody Map<String, Object> body) {
        Jwt jwt = read(body);
        int comp = company(jwt);
        var result = tenant.in(comp, db -> {
            int candidate = candidate(db, jwt);
            return Map.of(
                "candidate_id", candidate,
                "profil", db.queryForMap("SELECT name, email, phone, city, availability, level, array_to_string(skills, ',') AS skills, created_at FROM candidates WHERE id=?", candidate),
                "candidatures", db.queryForList("SELECT o.title, a.cover_letter, a.created_at FROM applications a JOIN offers o ON o.id=a.offer_id WHERE a.candidate_id=?", candidate),
                "consentements", db.queryForList("SELECT purpose, created_at, expires_at FROM consents WHERE candidate_id=?", candidate));
        });
        audit.record(comp, null, "export candidat (self-service)", "application:" + jwt.getSubject());
        return result;
    }

    /** Retire les consentements et les candidatures, puis anonymise immédiatement (confirmation explicite requise). */
    @PostMapping("/erase")
    Map<String, Boolean> erase(@RequestBody Map<String, Object> body) {
        Jwt jwt = read(body);
        if (Boolean.FALSE.equals(body.get("confirm"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Confirmation explicite requise (confirm: true)");
        }
        int comp = company(jwt);
        tenant.in(comp, db -> {
            int candidate = candidate(db, jwt);
            db.update("UPDATE applications SET rejected_at=now(), rejection_reason='retrait du candidat' WHERE candidate_id=? AND rejected_at IS NULL", candidate);
            db.update("UPDATE consents SET expires_at=now() WHERE candidate_id=?", candidate);
            return candidate;
        });
        audit.record(comp, null, "effacement demandé par candidat", "application:" + jwt.getSubject());
        revocation.revoke(jwt.getId(), null, jwt.getExpiresAt());
        retention.purge();
        return Map.of("ok", true);
    }

    private int candidate(org.springframework.jdbc.core.JdbcTemplate db, Jwt jwt) {
        var found = db.queryForList("SELECT k.id FROM applications a JOIN candidates k ON k.id=a.candidate_id WHERE a.id=? AND k.anonymized_at IS NULL", Integer.class, Integer.parseInt(jwt.getSubject()));
        if (found.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Données déjà effacées");
        return found.get(0);
    }

    private Jwt read(Map<String, Object> body) {
        try {
            Jwt jwt = decoder.decode(String.valueOf(body.getOrDefault("token", "")));
            if ("tracking".equals(jwt.getClaimAsString("use"))) return jwt;
        } catch (JwtException | IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Lien invalide ou expiré");
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Lien invalide");
    }

    private static int company(Jwt jwt) { return ((Number) jwt.getClaim("company")).intValue(); }
}
