package com.talenthub.web;

import com.talenthub.service.AuditService;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Console de l'administrateur du service (superadmin) :
 * supervision des locataires, plans, conformité, et accès support strictement tracé.
 */
@RestController
@RequestMapping("/api/v1/platform")
@PreAuthorize("hasRole('superadmin')")
public class ServiceAdminController {
    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public ServiceAdminController(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @GetMapping("/tenants")
    List<Map<String, Object>> tenants() {
        return jdbc.queryForList("""
            SELECT c.id, c.name, c.kind, c.plan, c.subscription_status, c.active,
                   c.max_offers, c.max_users, c.max_applications, c.retention_days,
                   c.career_slug, c.career_domain,
                   (SELECT count(*) FROM users u WHERE u.company_id=c.id) AS users_count,
                   (SELECT count(*) FROM offers o WHERE o.company_id=c.id AND o.status='publiée') AS active_offers_count,
                   (SELECT count(*) FROM applications a WHERE a.company_id=c.id) AS applications_count
            FROM companies c
            ORDER BY c.id
            """);
    }

    @PutMapping("/tenants/{id}")
    Map<String, Boolean> updateTenant(@PathVariable int id, @RequestBody Map<String, Object> body, @AuthenticationPrincipal Jwt jwt) {
        String plan = body.get("plan") == null ? null : String.valueOf(body.get("plan"));
        Integer maxOffers = body.get("max_offers") instanceof Number n ? n.intValue() : null;
        Integer maxUsers = body.get("max_users") instanceof Number n ? n.intValue() : null;
        Integer maxApps = body.get("max_applications") instanceof Number n ? n.intValue() : null;
        Boolean active = body.get("active") instanceof Boolean b ? b : null;

        int changed = jdbc.update("""
            UPDATE companies
            SET plan=COALESCE(?, plan),
                max_offers=COALESCE(?, max_offers),
                max_users=COALESCE(?, max_users),
                max_applications=COALESCE(?, max_applications),
                active=COALESCE(?, active)
            WHERE id=?
            """, plan, maxOffers, maxUsers, maxApps, active, id);
        if (changed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Locataire introuvable");
        audit.record(id, Integer.parseInt(jwt.getSubject()), "supervision plan locataire", "company:" + id);
        return Map.of("ok", true);
    }

    /** Ouvre une session de support temporaire (max 60 min) avec motif obligatoire et journalisation. */
    @PostMapping("/tenants/{id}/support")
    Map<String, Object> startSupport(@PathVariable int id, @RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String reason = body.getOrDefault("reason", "").trim();
        if (reason.length() < 10) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Motif de support obligatoire (10 caractères minimum)");
        }
        int superadminId = Integer.parseInt(jwt.getSubject());
        Instant expires = Instant.now().plusSeconds(3600);
        Integer sessionId = jdbc.queryForObject(
            "INSERT INTO support_sessions(superadmin_id,company_id,reason,expires_at) VALUES (?,?,?,?) RETURNING id",
            Integer.class, superadminId, id, reason, java.sql.Timestamp.from(expires));
        audit.record(id, superadminId, "ouverture accès support", "session:" + sessionId + " — " + reason);
        return Map.of("ok", true, "session_id", sessionId, "expires_at", expires.toString());
    }

    @PostMapping("/support/{sessionId}/end")
    Map<String, Boolean> endSupport(@PathVariable int sessionId, @AuthenticationPrincipal Jwt jwt) {
        var rows = jdbc.queryForList("UPDATE support_sessions SET ended_at=now() WHERE id=? AND ended_at IS NULL RETURNING company_id", Integer.class, sessionId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Session support introuvable ou déjà clôturée");
        audit.record(rows.get(0), Integer.parseInt(jwt.getSubject()), "clôture accès support", "session:" + sessionId);
        return Map.of("ok", true);
    }

    @GetMapping("/support")
    List<Map<String, Object>> supportHistory() {
        return jdbc.queryForList("""
            SELECT s.id, s.superadmin_id, s.company_id, c.name AS company_name, s.reason, s.started_at, s.expires_at, s.ended_at
            FROM support_sessions s JOIN companies c ON c.id=s.company_id
            ORDER BY s.id DESC LIMIT 100
            """);
    }

    @GetMapping("/compliance")
    Map<String, Object> compliance() {
        return Map.of(
            "total_companies", jdbc.queryForObject("SELECT count(*) FROM companies", Integer.class),
            "total_candidates", jdbc.queryForObject("SELECT count(*) FROM candidates WHERE anonymized_at IS NULL", Integer.class),
            "anonymized_candidates", jdbc.queryForObject("SELECT count(*) FROM candidates WHERE anonymized_at IS NOT NULL", Integer.class),
            "expiring_consents_30d", jdbc.queryForObject("SELECT count(*) FROM consents WHERE expires_at BETWEEN now() AND now() + interval '30 days'", Integer.class));
    }
}
