package com.talenthub.web;

import com.talenthub.service.AuditService;
import com.talenthub.service.TenantDb;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/offers")
public class OfferAdminController {
    private static final Map<String, String> NEXT = Map.of("brouillon", "à valider", "à valider", "publiée", "publiée", "close", "close", "archivée");
    private final TenantDb tenant;
    private final AuditService audit;

    public OfferAdminController(TenantDb tenant, AuditService audit) {
        this.tenant = tenant;
        this.audit = audit;
    }

    @GetMapping("/manage")
    List<Map<String, Object>> manage(@AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> db.queryForList("SELECT id, title, status, closes_on, salary_min, salary_max, currency, cost_cents, budget_approved_at, auto_advance_score FROM offers ORDER BY id DESC"));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Object> create(@RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        for (String key : List.of("title", "description", "location", "contract")) {
            if (body.getOrDefault(key, "").isBlank()) throw error(HttpStatus.BAD_REQUEST, "Champs obligatoires manquants");
        }
        String years = body.getOrDefault("min_years", "");
        String salaryMin = body.getOrDefault("salary_min", "");
        String salary = body.getOrDefault("salary_max", "");
        String cost = body.getOrDefault("cost_cents", "0");
        String closes = body.getOrDefault("closes_on", "");
        if (!years.matches("\\d{0,2}") || !salaryMin.matches("\\d{0,9}") || !salary.matches("\\d{0,9}") || !cost.matches("\\d{0,9}") || !closes.matches("(\\d{4}-\\d{2}-\\d{2})?"))
            throw error(HttpStatus.BAD_REQUEST, "Nombre ou date invalide");
        int company = company(jwt);
        Integer createdId = tenant.in(company, db -> {
            Integer id = db.queryForObject("""
                INSERT INTO offers(company_id,title,description,location,contract,min_years,salary_min,salary_max,cost_cents,currency,remote_policy,department,closes_on)
                VALUES (?,?,?,?,?,COALESCE(NULLIF(?,'')::int,0),NULLIF(?,'')::int,NULLIF(?,'')::int,COALESCE(NULLIF(?,'')::int,0),?,?,?,NULLIF(?,'')::date)
                RETURNING id
                """, Integer.class, company, body.get("title"), body.get("description"), body.get("location"), body.get("contract"),
                years, salaryMin, salary, cost,
                body.getOrDefault("currency", "MAD"), body.getOrDefault("remote_policy", "sur site"), body.getOrDefault("department", ""), closes);
            var required = list(body.get("required"));
            var skills = new LinkedHashSet<>(list(body.get("skills")));
            skills.addAll(required);
            for (String skill : skills) {
                db.update("INSERT INTO criteria(company_id,offer_id,label,weight,eliminatory) VALUES (?,?,?,10,?)", company, id, skill, required.contains(skill));
            }
            var stages = list(body.get("stages"));
            if (stages.isEmpty()) stages = List.of("Tri", "Entretien téléphonique", "Test", "Entretien", "Offre", "Embauche");
            for (int i = 0; i < stages.size(); i++) {
                db.update("INSERT INTO stages(company_id,offer_id,label,position) VALUES (?,?,?,?)", company, id, stages.get(i), i);
            }
            return id;
        });
        audit.record(company, Integer.parseInt(jwt.getSubject()), "création d'offre", "offer:" + createdId);
        return Map.of("id", createdId);
    }

    /** A2 : Validation budgétaire distincte avant publication. */
    @PutMapping("/{id}/budget-approve")
    @PreAuthorize("hasAnyRole('manager','admin')")
    Map<String, Boolean> approveBudget(@PathVariable int id, @AuthenticationPrincipal Jwt jwt) {
        int company = company(jwt);
        int user = Integer.parseInt(jwt.getSubject());
        int changed = tenant.in(company, db -> db.update(
            "UPDATE offers SET budget_approved_by=?, budget_approved_at=now() WHERE id=? AND status IN ('brouillon','à valider')",
            user, id));
        if (changed == 0) throw error(HttpStatus.CONFLICT, "Offre introuvable ou déjà publiée/close");
        audit.record(company, user, "validation budgétaire", "offer:" + id);
        return Map.of("ok", true);
    }

    /** Circuit : brouillon, à valider, publiée, close, archivée. La publication revient au manager. */
    @PatchMapping("/{id}")
    Map<String, String> advance(@PathVariable int id, @AuthenticationPrincipal Jwt jwt) {
        int company = company(jwt);
        String nextStatus = tenant.in(company, db -> {
            var status = db.queryForList("SELECT status FROM offers WHERE id=? FOR UPDATE", String.class, id);
            if (status.isEmpty()) throw error(HttpStatus.NOT_FOUND, "Offre introuvable");
            boolean approval = db.queryForObject("SELECT approval_required FROM companies WHERE id=?", Boolean.class, company);
            String next = !approval && status.get(0).equals("brouillon") ? "publiée" : NEXT.get(status.get(0));
            if (next == null) throw error(HttpStatus.CONFLICT, "Offre archivée");
            var allowed = next.equals("publiée") && approval ? List.of("manager", "admin") : List.of("recruteur", "admin");
            if (!allowed.contains(jwt.getClaimAsString("role"))) throw error(HttpStatus.FORBIDDEN, "Votre rôle ne permet pas cette action");
            if (next.equals("publiée")) {
                Integer max = db.queryForObject("SELECT max_offers FROM companies WHERE id=?", Integer.class, company);
                db.queryForList("SELECT id FROM offers WHERE status='publiée' FOR UPDATE");
                if (max != null && db.queryForObject("SELECT count(*) FROM offers WHERE status='publiée'", Integer.class) >= max)
                    throw error(HttpStatus.CONFLICT, "Quota d’offres actives atteint");
            }
            if (next.equals("archivée")) {
                db.update("UPDATE offers SET status=?, archived_at=now() WHERE id=?", next, id);
            } else {
                db.update("UPDATE offers SET status=? WHERE id=?", next, id);
            }
            return next;
        });
        audit.record(company, Integer.parseInt(jwt.getSubject()), "changement statut offre", "offer:" + id + " -> " + nextStatus);
        return Map.of("status", nextStatus);
    }

    /** Une offre close redevient publiée, sans date de clôture. */
    @PostMapping("/{id}/republish")
    @PreAuthorize("hasAnyRole('manager','admin')")
    Map<String, Boolean> republish(@PathVariable int id, @AuthenticationPrincipal Jwt jwt) {
        int company = company(jwt);
        tenant.in(company, db -> {
            Integer max = db.queryForObject("SELECT max_offers FROM companies WHERE id=?", Integer.class, company);
            if (max != null && db.queryForObject("SELECT count(*) FROM offers WHERE status='publiée'", Integer.class) >= max)
                throw error(HttpStatus.CONFLICT, "Quota d’offres actives atteint");
            if (db.update("UPDATE offers SET status='publiée', closes_on=NULL WHERE id=? AND status='close'", id) == 0)
                throw error(HttpStatus.CONFLICT, "Seule une offre close peut être republiée");
            return true;
        });
        audit.record(company, Integer.parseInt(jwt.getSubject()), "republication offre", "offer:" + id);
        return Map.of("ok", true);
    }

    @PutMapping("/{id}/rule")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Boolean> rule(@PathVariable int id, @RequestBody Map<String, Integer> body, @AuthenticationPrincipal Jwt jwt) {
        Integer score = body.get("score");
        if (score != null && (score < 0 || score > 100)) throw error(HttpStatus.BAD_REQUEST, "Seuil de 0 à 100");
        int changed = tenant.in(company(jwt), db -> db.update("UPDATE offers SET auto_advance_score=? WHERE id=?", score, id));
        if (changed == 0) throw error(HttpStatus.NOT_FOUND, "Offre introuvable");
        return Map.of("ok", true);
    }

    @PostMapping("/{id}/duplicate")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Object> duplicate(@PathVariable int id, @AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> {
            var copy = db.queryForList("INSERT INTO offers(company_id,title,description,location,contract,min_years,salary_min,salary_max,currency,remote_policy,department) SELECT company_id,title,description,location,contract,min_years,salary_min,salary_max,currency,remote_policy,department FROM offers WHERE id=? RETURNING id", Integer.class, id);
            if (copy.isEmpty()) throw error(HttpStatus.NOT_FOUND, "Offre introuvable");
            db.update("INSERT INTO criteria(company_id,offer_id,label,weight,eliminatory) SELECT company_id,?,label,weight,eliminatory FROM criteria WHERE offer_id=?", copy.get(0), id);
            db.update("INSERT INTO stages(company_id,offer_id,label,position) SELECT company_id,?,label,position FROM stages WHERE offer_id=?", copy.get(0), id);
            return Map.of("id", copy.get(0));
        });
    }

    private static List<String> list(String value) {
        return value == null ? List.of() : Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
    }
    private static int company(Jwt jwt) { return ((Number) jwt.getClaim("company")).intValue(); }
    private static ResponseStatusException error(HttpStatus status, String message) { return new ResponseStatusException(status, message); }
}
