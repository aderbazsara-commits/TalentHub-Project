package com.talenthub.web;

import com.talenthub.service.AuditService;
import com.talenthub.service.TenantDb;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** E1 : Modèles d'e-mails de l'entreprise. Variables : {{nom}}, {{offre}}, {{entreprise}}, {{lien}}. */
@RestController
@RequestMapping("/api/v1/templates")
public class TemplateController {
    private static final Set<String> ALLOWED = Set.of("reception", "refus", "entretien", "test", "promesse", "partage");
    private final TenantDb tenant;
    private final AuditService audit;

    public TemplateController(TenantDb tenant, AuditService audit) {
        this.tenant = tenant;
        this.audit = audit;
    }

    @GetMapping
    List<Map<String, Object>> list(@AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> db.queryForList("SELECT name, subject, body FROM templates ORDER BY name"));
    }

    @GetMapping("/meta")
    Map<String, Object> meta(@AuthenticationPrincipal Jwt jwt) {
        int company = company(jwt);
        return tenant.in(company, db -> {
            var c = db.queryForMap("SELECT name, COALESCE(email_domain,'') AS email_domain, dkim_verified FROM companies WHERE id=?", company);
            var recent = db.queryForList("""
                SELECT m.id, m.recipient, m.delivery_status, m.created_at, m.rendered, k.name AS candidate_name
                FROM messages m
                JOIN applications a ON a.id=m.application_id
                JOIN candidates k ON k.id=a.candidate_id
                ORDER BY m.id DESC LIMIT 20
                """);
            return Map.of("company", c, "recent_messages", recent);
        });
    }

    @PutMapping("/{name}")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Boolean> save(@PathVariable String name, @RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String subject = body.getOrDefault("subject", "").trim(), text = body.getOrDefault("body", "").trim();
        if (!ALLOWED.contains(name) || subject.isEmpty() || subject.length() > 200 || subject.contains("\n") || text.isEmpty() || text.length() > 5000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Modèle invalide");
        int company = company(jwt);
        tenant.in(company, db -> {
            db.update("DELETE FROM templates WHERE name=?", name);
            return db.update("INSERT INTO templates(company_id,name,subject,body) VALUES (?,?,?,?)", company, name, subject, text);
        });
        audit.record(company, Integer.parseInt(jwt.getSubject()), "modification modèle e-mail", "template:" + name);
        return Map.of("ok", true);
    }

    private static int company(Jwt jwt) { return ((Number) jwt.getClaim("company")).intValue(); }
}
