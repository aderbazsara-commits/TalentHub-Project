package com.talenthub.web;

import com.talenthub.service.MailService;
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
public class CommunicationController {
    private final TenantDb tenant;
    private final MailService mail;

    public CommunicationController(TenantDb tenant, MailService mail) {
        this.tenant = tenant;
        this.mail = mail;
    }

    @GetMapping("/applications/{id}/messages")
    List<Map<String, Object>> history(@PathVariable int id, @AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> db.queryForList("SELECT rendered, delivery_status, created_at FROM messages WHERE application_id=? ORDER BY id", id));
    }

    @PostMapping("/applications/{id}/messages")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Boolean> write(@PathVariable int id, @RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String text = body.getOrDefault("body", "").trim();
        if (text.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message vide");
        boolean exists = tenant.in(company(jwt), db -> db.queryForObject("SELECT count(*) FROM applications WHERE id=?", Integer.class, id) == 1);
        if (!exists) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Candidature introuvable");
        mail.send(company(jwt), id, "Message concernant votre candidature", text);
        return Map.of("ok", true);
    }

    @GetMapping("/candidates/{id}/export")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Object> export(@PathVariable int id, @AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> {
            var candidate = db.queryForList("SELECT name, email, phone, array_to_string(skills, ',') AS skills, created_at FROM candidates WHERE id=?", id);
            if (candidate.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Candidat introuvable");
            db.update("INSERT INTO audit_log(company_id,actor_id,action,resource) VALUES (?,?,'export',?)", company(jwt), Integer.parseInt(jwt.getSubject()), "candidate:" + id);
            return Map.of(
                "candidate", candidate.get(0),
                "applications", db.queryForList("SELECT o.title, a.created_at, a.rejected_at, a.rejection_reason FROM applications a JOIN offers o ON o.id=a.offer_id WHERE a.candidate_id=?", id),
                "messages", db.queryForList("SELECT m.rendered, m.created_at FROM messages m JOIN applications a ON a.id=m.application_id WHERE a.candidate_id=?", id),
                "consents", db.queryForList("SELECT purpose, created_at, expires_at FROM consents WHERE candidate_id=?", id));
        });
    }

    private static int company(Jwt jwt) { return ((Number) jwt.getClaim("company")).intValue(); }
}
