package com.talenthub.web;

import com.talenthub.service.TenantDb;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
public class IndicatorController {
    private final TenantDb tenant;

    public IndicatorController(TenantDb tenant) { this.tenant = tenant; }

    @GetMapping("/api/v1/indicators")
    Map<String, Object> indicators(@AuthenticationPrincipal Jwt jwt) {
        return tenant.in(((Number) jwt.getClaim("company")).intValue(), db -> Map.of(
            // temps passé dans une étape avant d'en sortir
            "delays", db.queryForList("""
                WITH moves AS (
                  SELECT t.from_stage, t.created_at - COALESCE(lag(t.created_at) OVER (PARTITION BY t.application_id ORDER BY t.created_at), a.created_at) AS spent
                  FROM transitions t JOIN applications a ON a.id = t.application_id)
                SELECT s.label, round(avg(extract(epoch FROM m.spent) / 86400)::numeric, 1) AS days
                FROM moves m JOIN stages s ON s.id = m.from_stage GROUP BY s.label ORDER BY min(s.position)
                """),
            "response", db.queryForList("SELECT round(avg(extract(epoch FROM rejected_at - created_at) / 86400)::numeric, 1) AS days, count(*) AS n FROM applications WHERE rejected_at IS NOT NULL"),
            "workload", db.queryForList("SELECT u.email AS label, count(DISTINCT t.application_id) AS n FROM transitions t JOIN users u ON u.id=t.actor_id WHERE t.created_at > now() - interval '30 days' GROUP BY u.email ORDER BY n DESC"),
            "sources", db.queryForList("SELECT COALESCE(a.source,'inconnue') AS label, count(*) AS total, count(*) FILTER (WHERE s.label='Embauche' AND a.rejected_at IS NULL) AS hired FROM applications a JOIN stages s ON s.id=a.stage_id GROUP BY 1 ORDER BY hired DESC, total DESC")));
    }
}
