package com.talenthub.web;

import com.talenthub.service.AuditService;
import com.talenthub.service.ElectronicSignatureService;
import com.talenthub.service.TenantDb;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** A4 : Connecteurs multi-canaux (webhooks / job boards) pour diffusion d'offres et suivi de provenance. */
@RestController
@RequestMapping("/api/v1/connectors")
@PreAuthorize("hasAnyRole('recruteur','admin')")
public class ConnectorController {
    private final TenantDb tenant;
    private final AuditService audit;

    public ConnectorController(TenantDb tenant, AuditService audit) {
        this.tenant = tenant;
        this.audit = audit;
    }

    @GetMapping
    List<Map<String, Object>> list(@AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> db.queryForList(
            "SELECT id, name, channel, target_url, active, last_status, last_run_at, created_at FROM external_connectors ORDER BY id DESC"));
    }

    @PostMapping
    Map<String, Object> create(@RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String name = body.getOrDefault("name", "").trim();
        String channel = body.getOrDefault("channel", "").trim();
        String url = body.getOrDefault("target_url", "").trim();
        if (name.isEmpty() || channel.isEmpty() || (!url.isEmpty() && !(url.startsWith("https://") || url.startsWith("http://localhost")))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nom, canal et URL https obligatoires");
        }
        String secret = body.getOrDefault("secret", "");
        String secretHash = secret.isEmpty() ? null : ElectronicSignatureService.sha256(secret);
        int company = company(jwt);
        Integer id = tenant.in(company, db -> db.queryForObject(
            "INSERT INTO external_connectors(company_id,name,channel,target_url,secret_hash) VALUES (?,?,?,?,?) RETURNING id",
            Integer.class, company, name, channel, url, secretHash));
        audit.record(company, Integer.parseInt(jwt.getSubject()), "création connecteur", "connector:" + id);
        return Map.of("ok", true, "id", id);
    }

    @PostMapping("/{id}/dispatch")
    Map<String, Object> dispatch(@PathVariable int id, @AuthenticationPrincipal Jwt jwt) {
        int company = company(jwt);
        var updated = tenant.in(company, db -> {
            int count = db.queryForObject("SELECT count(*) FROM offers WHERE status='publiée'", Integer.class);
            int changed = db.update("UPDATE external_connectors SET last_status=?, last_run_at=now() WHERE id=? AND active",
                "prêt (" + count + " offres publiées)", id);
            if (changed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Connecteur introuvable ou inactif");
            return count;
        });
        audit.record(company, Integer.parseInt(jwt.getSubject()), "diffusion connecteur", "connector:" + id);
        return Map.of("ok", true, "published_offers", updated);
    }

    @DeleteMapping("/{id}")
    Map<String, Boolean> delete(@PathVariable int id, @AuthenticationPrincipal Jwt jwt) {
        int changed = tenant.in(company(jwt), db -> db.update("DELETE FROM external_connectors WHERE id=?", id));
        if (changed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Connecteur introuvable");
        return Map.of("ok", true);
    }

    private static int company(Jwt jwt) { return ((Number) jwt.getClaim("company")).intValue(); }
}
