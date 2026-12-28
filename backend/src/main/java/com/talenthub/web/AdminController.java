package com.talenthub.web;

import com.talenthub.service.AuditService;
import com.talenthub.service.TenantDb;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Console de l'administrateur d'entreprise. */
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('admin')")
public class AdminController {
    private final TenantDb tenant;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final AuditService audit;

    public AdminController(TenantDb tenant, JdbcTemplate jdbc, PasswordEncoder encoder, AuditService audit) {
        this.tenant = tenant;
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.audit = audit;
    }

    @GetMapping
    Map<String, Object> overview(@AuthenticationPrincipal Jwt jwt) {
        int company = company(jwt);
        return tenant.in(company, db -> {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("company_name", db.queryForObject("SELECT name FROM companies WHERE id=?", String.class, company));
            result.put("retention_days", db.queryForObject("SELECT retention_days FROM companies WHERE id=?", Integer.class, company));
            result.put("approval_required", db.queryForObject("SELECT approval_required FROM companies WHERE id=?", Boolean.class, company));
            result.put("career_slug", String.valueOf(db.queryForObject("SELECT COALESCE(career_slug,'') FROM companies WHERE id=?", String.class, company)));
            result.put("career_domain", String.valueOf(db.queryForObject("SELECT COALESCE(career_domain,'') FROM companies WHERE id=?", String.class, company)));
            result.put("seo_title", String.valueOf(db.queryForObject("SELECT COALESCE(seo_title,'') FROM companies WHERE id=?", String.class, company)));
            result.put("seo_description", String.valueOf(db.queryForObject("SELECT COALESCE(seo_description,'') FROM companies WHERE id=?", String.class, company)));
            result.put("email_domain", String.valueOf(db.queryForObject("SELECT COALESCE(email_domain,'') FROM companies WHERE id=?", String.class, company)));
            result.put("dkim_verified", db.queryForObject("SELECT dkim_verified FROM companies WHERE id=?", Boolean.class, company));
            result.put("users", db.queryForList("SELECT id, email, role, timezone FROM users ORDER BY email"));
            result.put("audit", db.queryForList("SELECT a.id, a.created_at, a.action, a.resource, u.email FROM audit_log a LEFT JOIN users u ON u.id=a.actor_id ORDER BY a.id DESC LIMIT 50"));
            return result;
        });
    }

    /** E3 : Consultation paginée et filtrable du journal d'audit. */
    @GetMapping("/audit")
    Map<String, Object> auditLog(
            @RequestParam(defaultValue = "") String action,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @AuthenticationPrincipal Jwt jwt) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(200, Math.max(1, size));
        int offset = safePage * safeSize;
        return tenant.in(company(jwt), db -> {
            String where = action.isBlank() ? "" : " WHERE a.action ILIKE ?";
            Object[] countParams = action.isBlank() ? new Object[0] : new Object[]{"%" + action + "%"};
            Object[] pageParams = action.isBlank() ? new Object[]{safeSize, offset} : new Object[]{"%" + action + "%", safeSize, offset};
            Integer total = db.queryForObject("SELECT count(*) FROM audit_log a" + where, Integer.class, countParams);
            var items = db.queryForList(
                "SELECT a.id, a.created_at, a.action, a.resource, a.ip_address, u.email FROM audit_log a LEFT JOIN users u ON u.id=a.actor_id"
                    + where + " ORDER BY a.id DESC LIMIT ? OFFSET ?", pageParams);
            return Map.of("items", items, "total", total == null ? 0 : total, "page", safePage, "size", safeSize);
        });
    }

    @PostMapping("/users")
    Map<String, Boolean> addUser(@RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String email = body.getOrDefault("email", "").trim(), password = body.getOrDefault("password", ""), role = body.getOrDefault("role", "");
        if (!email.matches("\\S+@\\S+\\.\\S+") || password.length() < 8 || password.length() > 70 || !Set.of("recruteur", "manager", "admin").contains(role))
            throw error(HttpStatus.BAD_REQUEST, "E-mail, rôle ou mot de passe (8 caractères minimum) invalide");
        int company = company(jwt);
        try {
            tenant.in(company, db -> {
                Integer maxUsers = db.queryForObject("SELECT max_users FROM companies WHERE id=?", Integer.class, company);
                if (maxUsers != null && db.queryForObject("SELECT count(*) FROM users", Integer.class) >= maxUsers) {
                    throw error(HttpStatus.CONFLICT, "Quota d’utilisateurs atteint pour votre plan");
                }
                return db.update("INSERT INTO users(company_id,email,password_hash,role) VALUES (?,?,?,?)", company, email, encoder.encode(password), role);
            });
            audit.record(company, Integer.parseInt(jwt.getSubject()), "création d’un utilisateur", email);
            return Map.of("ok", true);
        } catch (DuplicateKeyException e) {
            throw error(HttpStatus.CONFLICT, "Cet e-mail est déjà utilisé");
        }
    }

    @PutMapping("/retention")
    Map<String, Boolean> retention(@RequestBody Map<String, Integer> body, @AuthenticationPrincipal Jwt jwt) {
        Integer days = body.get("days");
        if (days == null || days < 30 || days > 3650) throw error(HttpStatus.BAD_REQUEST, "Entre 30 et 3650 jours");
        int company = company(jwt);
        jdbc.update("UPDATE companies SET retention_days=? WHERE id=?", days, company);
        audit.record(company, Integer.parseInt(jwt.getSubject()), "durée de conservation", days + " jours");
        return Map.of("ok", true);
    }

    @PutMapping("/approval")
    Map<String, Boolean> approval(@RequestBody Map<String, Boolean> body, @AuthenticationPrincipal Jwt jwt) {
        Boolean required = body.get("required");
        if (required == null) throw error(HttpStatus.BAD_REQUEST, "Valeur manquante");
        int company = company(jwt);
        jdbc.update("UPDATE companies SET approval_required=? WHERE id=?", required, company);
        audit.record(company, Integer.parseInt(jwt.getSubject()), "circuit d’approbation", required ? "activé" : "désactivé");
        return Map.of("ok", true);
    }

    @PutMapping("/email-domain")
    Map<String, Boolean> emailDomain(@RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String domain = body.getOrDefault("domain", "").trim().toLowerCase(Locale.ROOT);
        if (!domain.isEmpty() && !domain.matches("[a-z0-9.-]+\\.[a-z]{2,}")) throw error(HttpStatus.BAD_REQUEST, "Domaine invalide");
        int company = company(jwt);
        jdbc.update("UPDATE companies SET email_domain=NULLIF(?,'') WHERE id=?", domain, company);
        audit.record(company, Integer.parseInt(jwt.getSubject()), "domaine d'envoi e-mail", domain);
        return Map.of("ok", true);
    }

    private static int company(Jwt jwt) { return ((Number) jwt.getClaim("company")).intValue(); }
    private static ResponseStatusException error(HttpStatus status, String message) { return new ResponseStatusException(status, message); }
}
