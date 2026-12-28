package com.talenthub.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.talenthub.service.AuditService;
import com.talenthub.service.TenantDb;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Évaluations indépendantes (à l'aveugle) avec grilles configurables par étape (D4)
 * et tableau de bord de base (E4).
 */
@RestController
@RequestMapping("/api/v1")
public class ReviewController {
    record ScorecardCriterion(String label, int weight) {}
    record ScorecardPayload(String title, List<ScorecardCriterion> criteria) {}

    private static final List<ScorecardCriterion> DEFAULT_CRITERIA = List.of(
        new ScorecardCriterion("technique", 1),
        new ScorecardCriterion("communication", 1),
        new ScorecardCriterion("motivation", 1));

    private final TenantDb tenant;
    private final ObjectMapper json;
    private final AuditService audit;

    public ReviewController(TenantDb tenant, ObjectMapper json, AuditService audit) {
        this.tenant = tenant;
        this.json = json;
        this.audit = audit;
    }

    @GetMapping("/stages/{stageId}/scorecard")
    Map<String, Object> getScorecard(@PathVariable int stageId, @AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> loadScorecard(db, stageId));
    }

    @PutMapping("/stages/{stageId}/scorecard")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Object> saveScorecard(@PathVariable int stageId, @RequestBody ScorecardPayload payload, @AuthenticationPrincipal Jwt jwt) {
        if (payload.title() == null || payload.title().isBlank()
                || payload.criteria() == null || payload.criteria().isEmpty()
                || payload.criteria().stream().anyMatch(c -> c.label() == null || c.label().isBlank() || c.weight() <= 0)) {
            throw error(HttpStatus.BAD_REQUEST, "Titre et critères pondérés positifs obligatoires");
        }
        String criteriaJson = write(payload.criteria());
        int company = company(jwt);
        tenant.in(company, db -> {
            if (db.queryForObject("SELECT count(*) FROM stages WHERE id=?", Integer.class, stageId) == 0)
                throw error(HttpStatus.NOT_FOUND, "Étape introuvable");
            db.update("DELETE FROM stage_scorecards WHERE stage_id=?", stageId);
            return db.update("INSERT INTO stage_scorecards(company_id,stage_id,title,criteria) VALUES (?,?,?,?::jsonb)",
                company, stageId, payload.title().trim(), criteriaJson);
        });
        audit.record(company, user(jwt), "configuration grille évaluation", "stage:" + stageId);
        return Map.of("ok", true);
    }

    @GetMapping("/applications/{id}/evaluations")
    List<Map<String, Object>> list(@PathVariable int id, @AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> visible(db, id, jwt));
    }

    @PostMapping("/applications/{id}/evaluations")
    List<Map<String, Object>> submit(@PathVariable int id, @RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String advice = body.get("recommendation");
        if (advice == null || !Set.of("Favorable", "Réservé", "Défavorable").contains(advice))
            throw error(HttpStatus.BAD_REQUEST, "Avis obligatoire");
        int company = company(jwt);
        return tenant.in(company, db -> {
            var stage = db.queryForList("SELECT stage_id FROM applications WHERE id=? FOR UPDATE", Integer.class, id);
            if (stage.isEmpty()) throw error(HttpStatus.NOT_FOUND, "Candidature introuvable");
            int stageId = stage.get(0);
            if (db.queryForObject("SELECT count(*) FROM evaluations WHERE application_id=? AND user_id=? AND stage_id=?", Integer.class, id, user(jwt), stageId) > 0)
                throw error(HttpStatus.CONFLICT, "Évaluation déjà soumise pour cette étape");

            @SuppressWarnings("unchecked")
            List<ScorecardCriterion> criteria = (List<ScorecardCriterion>) loadScorecard(db, stageId).get("criteria");
            var scores = new LinkedHashMap<String, Object>();
            double weightedSum = 0;
            int totalWeight = 0;
            for (ScorecardCriterion c : criteria) {
                String value = String.valueOf(body.get(c.label()));
                if (!value.matches("[1-5]")) throw error(HttpStatus.BAD_REQUEST, "Note de 1 à 5 obligatoire pour : " + c.label());
                int v = Integer.parseInt(value);
                scores.put(c.label(), v);
                weightedSum += v * c.weight();
                totalWeight += c.weight();
            }
            if (totalWeight > 0) {
                scores.put("_weighted_avg", Math.round((weightedSum / totalWeight) * 100.0) / 100.0);
            }
            db.update("INSERT INTO evaluations(company_id,application_id,user_id,stage_id,scores,recommendation,comment) VALUES (?,?,?,?,?::jsonb,?,?)",
                company, id, user(jwt), stageId, write(scores), advice, body.getOrDefault("comment", ""));
            db.update("INSERT INTO audit_log(company_id,actor_id,action,resource) VALUES (?,?,'soumission évaluation',?)", company, user(jwt), "application:" + id);
            return visible(db, id, jwt);
        });
    }

    private Map<String, Object> loadScorecard(JdbcTemplate db, int stageId) {
        var rows = db.queryForList("SELECT title, criteria::text AS criteria FROM stage_scorecards WHERE stage_id=? ORDER BY id DESC LIMIT 1", stageId);
        if (rows.isEmpty()) {
            return Map.of("title", "Grille standard", "criteria", DEFAULT_CRITERIA, "custom", false);
        }
        try {
            ScorecardCriterion[] parsed = json.readValue((String) rows.get(0).get("criteria"), ScorecardCriterion[].class);
            return Map.of("title", rows.get(0).get("title"), "criteria", List.of(parsed), "custom", true);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Évaluation à l'aveugle : seules les étapes où l'utilisateur a soumis son avis. */
    private List<Map<String, Object>> visible(JdbcTemplate db, int id, Jwt jwt) {
        db.update("INSERT INTO audit_log(company_id,actor_id,action,resource) VALUES (?,?,'consultation des évaluations',?)", company(jwt), user(jwt), "application:" + id);
        var rows = db.queryForList("SELECT e.scores::text AS scores, e.recommendation, e.comment, u.email FROM evaluations e JOIN users u ON u.id=e.user_id WHERE e.application_id=? AND e.stage_id IN (SELECT stage_id FROM evaluations WHERE application_id=? AND user_id=?)", id, id, user(jwt));
        for (var row : rows) {
            try { row.put("scores", json.readTree((String) row.get("scores"))); }
            catch (JsonProcessingException e) { throw new IllegalStateException(e); }
        }
        return rows;
    }

    @GetMapping("/stats")
    Map<String, Object> stats(@AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> {
            var result = new HashMap<String, Object>();
            result.put("stages", db.queryForList("SELECT s.label, count(*) AS n FROM applications a JOIN stages s ON s.id=a.stage_id WHERE a.rejected_at IS NULL GROUP BY s.label, s.position ORDER BY s.position"));
            result.put("sources", db.queryForList("SELECT COALESCE(source,'inconnue') AS label, count(*) AS n FROM applications GROUP BY 1"));
            result.put("days", db.queryForObject("SELECT round(avg(extract(epoch FROM t.created_at - a.created_at)/86400)::numeric, 1)::text FROM transitions t JOIN applications a ON a.id=t.application_id JOIN stages s ON s.id=t.to_stage WHERE s.label='Embauche' AND a.stage_id=s.id", String.class));
            return result;
        });
    }

    private String write(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    private static int company(Jwt jwt) { return ((Number) jwt.getClaim("company")).intValue(); }
    private static int user(Jwt jwt) { return Integer.parseInt(jwt.getSubject()); }
    private static ResponseStatusException error(HttpStatus status, String message) { return new ResponseStatusException(status, message); }
}
