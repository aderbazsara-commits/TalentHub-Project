package com.talenthub.web;

import com.talenthub.service.AuditService;
import com.talenthub.service.TenantDb;
import java.util.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/**
 * C6 : Rapport d'équité agrégé (k-anonymat >= 5 par groupe, critères sensibles exclus du calcul).
 * E4 : Coût moyen par embauche calculé depuis offers.cost_cents.
 */
@RestController
@RequestMapping("/api/v1/indicators")
public class FairnessController {
    private static final int MIN_GROUP_SIZE = 5;
    private final TenantDb tenant;
    private final AuditService audit;

    public FairnessController(TenantDb tenant, AuditService audit) {
        this.tenant = tenant;
        this.audit = audit;
    }

    @GetMapping("/fairness")
    Map<String, Object> fairness(@AuthenticationPrincipal Jwt jwt) {
        int company = ((Number) jwt.getClaim("company")).intValue();
        var result = tenant.in(company, db -> {
            var bySource = db.queryForList("""
                SELECT COALESCE(a.source, 'inconnue') AS group_name,
                       count(*) AS n,
                       round(avg(COALESCE(m.correction, m.total))::numeric, 1) AS avg_score,
                       min(COALESCE(m.correction, m.total)) AS min_score,
                       max(COALESCE(m.correction, m.total)) AS max_score
                FROM applications a
                JOIN match_scores m ON m.application_id=a.id
                GROUP BY 1
                HAVING count(*) >= ?
                ORDER BY n DESC
                """, MIN_GROUP_SIZE);

            var byCity = db.queryForList("""
                SELECT COALESCE(NULLIF(a.city,''), COALESCE(NULLIF(k.city,''), 'Non renseignée')) AS group_name,
                       count(*) AS n,
                       round(avg(COALESCE(m.correction, m.total))::numeric, 1) AS avg_score
                FROM applications a
                JOIN candidates k ON k.id=a.candidate_id
                JOIN match_scores m ON m.application_id=a.id
                GROUP BY 1
                HAVING count(*) >= ?
                ORDER BY n DESC
                """, MIN_GROUP_SIZE);

            var histogram = db.queryForList("""
                SELECT CASE
                         WHEN s < 25 THEN '0-24'
                         WHEN s < 50 THEN '25-49'
                         WHEN s < 75 THEN '50-74'
                         ELSE '75-100'
                       END AS bucket,
                       count(*) AS n
                FROM (SELECT COALESCE(correction, total) AS s FROM match_scores) t
                GROUP BY 1 ORDER BY 1
                """);

            return Map.of(
                "model_version", "v2",
                "sensitive_criteria_excluded", List.of("âge", "genre", "origine", "photo", "situation familiale", "religion", "handicap"),
                "k_anonymity_min_group", MIN_GROUP_SIZE,
                "distribution", histogram,
                "by_source", bySource,
                "by_city", byCity);
        });
        audit.record(company, Integer.parseInt(jwt.getSubject()), "consultation rapport d'équité", "company:" + company);
        return result;
    }

    @GetMapping("/cost-per-hire")
    Map<String, Object> costPerHire(@AuthenticationPrincipal Jwt jwt) {
        return tenant.in(((Number) jwt.getClaim("company")).intValue(), db -> {
            var rows = db.queryForList("""
                SELECT count(DISTINCT a.id) AS hires,
                       COALESCE(sum(DISTINCT o.cost_cents), 0) AS total_cost_cents
                FROM applications a
                JOIN stages s ON s.id=a.stage_id
                JOIN offers o ON o.id=a.offer_id
                WHERE s.label='Embauche' AND a.rejected_at IS NULL
                """);
            long hires = ((Number) rows.get(0).get("hires")).longValue();
            long costCents = ((Number) rows.get(0).get("total_cost_cents")).longValue();
            return Map.of(
                "hires", hires,
                "total_cost_cents", costCents,
                "cost_per_hire_cents", hires > 0 ? costCents / hires : 0);
        });
    }
}
