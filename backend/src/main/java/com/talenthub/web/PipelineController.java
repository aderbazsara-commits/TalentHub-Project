package com.talenthub.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.talenthub.service.TenantDb;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class PipelineController {
    private static final java.util.Set<String> REASONS = java.util.Set.of("Compétences insuffisantes", "Expérience insuffisante", "Prétentions salariales", "Poste pourvu", "Candidature retirée", "Autre");
    private final TenantDb tenant;
    private final ObjectMapper json;

    private final com.talenthub.service.MailService mail;

    public PipelineController(TenantDb tenant, ObjectMapper json, com.talenthub.service.MailService mail) {
        this.mail = mail;
        this.tenant = tenant;
        this.json = json;
    }

    @GetMapping("/stages")
    List<Map<String, Object>> stages(@AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> db.queryForList("SELECT s.id, s.label, s.position, s.offer_id, o.title FROM stages s JOIN offers o ON o.id=s.offer_id ORDER BY s.position"));
    }

    @GetMapping("/applications")
    List<Map<String, Object>> applications(@AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> {
            db.update("INSERT INTO audit_log(company_id,actor_id,action,resource) VALUES (?,?,'consultation','applications')", company(jwt), user(jwt));
            var rows = db.queryForList("""
                SELECT a.id, a.candidate_id, a.offer_id, a.stage_id, a.rejected_at, a.rejection_reason,
                       a.created_at, a.source, a.cover_letter, a.expected_salary, a.city, a.availability, a.level,
                       a.potential_duplicate, a.auto_advanced,
                       o.title AS offer_title, k.name, k.email,
                       COALESCE(m.correction, m.total) AS total,
                       m.total AS original_score, m.correction, m.model_version, m.detail::text AS detail
                FROM applications a
                JOIN candidates k ON k.id=a.candidate_id
                JOIN offers o ON o.id=a.offer_id
                LEFT JOIN match_scores m ON m.application_id=a.id
                ORDER BY total DESC NULLS LAST, a.id
                """);
            for (var row : rows) {
                try {
                    if (row.get("detail") != null) row.put("detail", json.readTree((String) row.get("detail")));
                } catch (JsonProcessingException e) {
                    throw new IllegalStateException(e);
                }
            }
            return rows;
        });
    }

    /** Change d'étape, refuse avec motif ou corrige le score. */
    @PatchMapping("/applications/{id}")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Boolean> update(@PathVariable int id, @RequestBody Map<String, Object> body, @AuthenticationPrincipal Jwt jwt) {
        var done = tenant.in(company(jwt), db -> {
            var found = db.queryForList("SELECT offer_id, stage_id FROM applications WHERE id=? FOR UPDATE", id);
            if (found.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Candidature introuvable");
            if (body.get("score") instanceof Number score && score.intValue() >= 0 && score.intValue() <= 100) {
                db.update("UPDATE match_scores SET correction=? WHERE application_id=?", score.intValue(), id);
            } else if (Boolean.TRUE.equals(body.get("reject")) && body.get("reason") instanceof String reason && REASONS.contains(reason)) {
                db.update("UPDATE applications SET rejected_at=now(), rejection_reason=? WHERE id=?", reason.trim(), id);
            } else if (body.get("stage_id") instanceof Number stage
                    && db.queryForObject("SELECT count(*) FROM stages WHERE id=? AND offer_id=?", Integer.class, stage.intValue(), found.get(0).get("offer_id")) == 1) {
                db.update("UPDATE applications SET stage_id=? WHERE id=?", stage.intValue(), id);
                db.update("INSERT INTO transitions(company_id,application_id,from_stage,to_stage,actor_id) VALUES (?,?,?,?,?)", company(jwt), id, found.get(0).get("stage_id"), stage.intValue(), user(jwt));
            } else {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Demande invalide");
            }
            db.update("INSERT INTO audit_log(company_id,actor_id,action,resource) VALUES (?,?,'modification',?)", company(jwt), user(jwt), "application:" + id);
            return Map.of("ok", true);
        });
        if (Boolean.TRUE.equals(body.get("reject")) && body.get("score") == null) {
            mail.send(company(jwt), id, "Votre candidature", "Nous ne donnons pas suite à votre candidature. Merci de votre intérêt.");
        }
        return done;
    }

    private static int company(Jwt jwt) { return ((Number) jwt.getClaim("company")).intValue(); }
    private static int user(Jwt jwt) { return Integer.parseInt(jwt.getSubject()); }
}
