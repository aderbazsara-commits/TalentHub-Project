package com.talenthub.web;

import com.talenthub.service.AuditService;
import com.talenthub.service.TenantDb;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Partage cabinet vers client : seul le candidat reçoit le lien, peut accepter, refuser ou révoquer. */
@RestController
@RequestMapping("/api/v1")
public class ShareController {
    private final JdbcTemplate jdbc;
    private final TenantDb tenant;
    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final JavaMailSender mail;
    private final AuditService audit;
    private final String frontendUrl;
    private final String fromEmail;

    public ShareController(
            JdbcTemplate jdbc,
            TenantDb tenant,
            JwtEncoder encoder,
            JwtDecoder decoder,
            JavaMailSender mail,
            AuditService audit,
            @Value("${app.frontend-url:http://localhost:5173}") String frontendUrl,
            @Value("${app.mail.from:recrutement@talenthub.test}") String fromEmail) {
        this.jdbc = jdbc;
        this.tenant = tenant;
        this.encoder = encoder;
        this.decoder = decoder;
        this.mail = mail;
        this.audit = audit;
        this.frontendUrl = frontendUrl.replaceAll("/+$", "");
        this.fromEmail = fromEmail;
    }

    @PostMapping("/candidates/{id}/share")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Boolean> request(@PathVariable int id, @RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        int company = number(jwt, "company");
        if (jdbc.queryForObject("SELECT count(*) FROM companies WHERE id=? AND kind='cabinet'", Integer.class, company) == 0)
            throw error(HttpStatus.FORBIDDEN, "Réservé aux cabinets de recrutement");
        var target = jdbc.queryForList("SELECT c.id FROM users u JOIN companies c ON c.id=u.company_id WHERE u.email=? AND c.kind='entreprise'", Integer.class, body.getOrDefault("client_email", ""));
        if (target.isEmpty()) throw error(HttpStatus.NOT_FOUND, "Client introuvable");
        var emails = tenant.in(company, db -> db.queryForList("SELECT email FROM candidates WHERE id=? AND email IS NOT NULL", String.class, id));
        if (emails.isEmpty()) throw error(HttpStatus.NOT_FOUND, "Candidat introuvable");
        var claims = JwtClaimsSet.builder()
            .id(UUID.randomUUID().toString())
            .subject(String.valueOf(id))
            .claim("company", company)
            .claim("target", target.get(0))
            .claim("use", "share")
            .expiresAt(Instant.now().plusSeconds(604800))
            .build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        var message = new SimpleMailMessage();
        message.setFrom(fromEmail);
        message.setTo(emails.get(0));
        message.setSubject("Autorisez-vous le partage de votre profil ?");
        message.setText("Donnez ou refusez votre accord : " + frontendUrl + "/#partage/" + token);
        mail.send(message);
        audit.record(company, Integer.parseInt(jwt.getSubject()), "demande de partage cabinet", "candidate:" + id);
        return Map.of("ok", true);
    }

    @PostMapping("/share/view")
    Map<String, Object> view(@RequestBody Map<String, String> body) {
        Jwt jwt = read(body);
        String client = jdbc.queryForObject("SELECT name FROM companies WHERE id=?", String.class, number(jwt, "target"));
        String name = tenant.in(number(jwt, "company"), db -> db.queryForObject("SELECT name FROM candidates WHERE id=?", String.class, Integer.parseInt(jwt.getSubject())));
        return Map.of("name", String.valueOf(name), "client", String.valueOf(client));
    }

    @PostMapping("/share/accept")
    Map<String, Boolean> accept(@RequestBody Map<String, String> body) {
        Jwt jwt = read(body);
        int source = number(jwt, "company"), target = number(jwt, "target"), id = Integer.parseInt(jwt.getSubject());
        var profile = tenant.in(source, db -> db.queryForMap("SELECT name, email, phone, city, availability, level, array_to_string(skills, ',') AS skills FROM candidates WHERE id=? AND anonymized_at IS NULL", id));
        tenant.in(target, db -> {
            db.update("INSERT INTO candidates(company_id,name,email,phone,city,availability,level,skills) VALUES (?,?,?,?,?,?,?,string_to_array(?, ',')) ON CONFLICT (company_id,email) DO NOTHING",
                target, profile.get("name"), profile.get("email"), profile.get("phone"), profile.get("city"), profile.get("availability"), profile.get("level"), profile.get("skills"));
            return db.update("INSERT INTO consents(company_id,candidate_id,purpose,expires_at) SELECT ?, k.id, 'partage', now() + c.retention_days * interval '1 day' FROM candidates k JOIN companies c ON c.id=k.company_id WHERE k.email=?",
                target, profile.get("email"));
        });
        tenant.in(source, db -> db.update("INSERT INTO consents(company_id,candidate_id,purpose,shared_with,expires_at) VALUES (?,?,'partage accepté',?,now())", source, id, target));
        audit.record(source, null, "partage accepté par le candidat", "candidate:" + id + " -> company:" + target);
        return Map.of("ok", true);
    }

    @PostMapping("/share/reject")
    Map<String, Boolean> reject(@RequestBody Map<String, String> body) {
        Jwt jwt = read(body);
        int source = number(jwt, "company"), target = number(jwt, "target"), id = Integer.parseInt(jwt.getSubject());
        tenant.in(source, db -> db.update("INSERT INTO consents(company_id,candidate_id,purpose,shared_with,expires_at) VALUES (?,?,'partage refusé',?,now())", source, id, target));
        audit.record(source, null, "partage refusé par le candidat", "candidate:" + id + " -> company:" + target);
        return Map.of("ok", true);
    }

    /** Révocation d'un consentement de partage existant. */
    @PostMapping("/share/revoke")
    Map<String, Boolean> revoke(@RequestBody Map<String, String> body) {
        Jwt jwt = read(body);
        int source = number(jwt, "company"), target = number(jwt, "target"), id = Integer.parseInt(jwt.getSubject());
        var email = tenant.in(source, db -> db.queryForList("SELECT email FROM candidates WHERE id=?", String.class, id));
        if (!email.isEmpty() && email.get(0) != null) {
            tenant.in(target, db -> db.update("UPDATE consents SET expires_at=now() WHERE purpose='partage' AND candidate_id IN (SELECT id FROM candidates WHERE email=?)", email.get(0)));
        }
        tenant.in(source, db -> db.update("INSERT INTO consents(company_id,candidate_id,purpose,shared_with,expires_at) VALUES (?,?,'partage révoqué',?,now())", source, id, target));
        audit.record(source, null, "partage révoqué", "candidate:" + id + " -> company:" + target);
        return Map.of("ok", true);
    }

    private Jwt read(Map<String, String> body) {
        try {
            Jwt jwt = decoder.decode(body.getOrDefault("token", ""));
            if ("share".equals(jwt.getClaimAsString("use"))) return jwt;
        } catch (JwtException | IllegalArgumentException e) {
            throw error(HttpStatus.UNAUTHORIZED, "Lien invalide ou expiré");
        }
        throw error(HttpStatus.UNAUTHORIZED, "Lien invalide");
    }

    private static int number(Jwt jwt, String claim) { return ((Number) jwt.getClaim(claim)).intValue(); }
    private static ResponseStatusException error(HttpStatus status, String message) { return new ResponseStatusException(status, message); }
}
