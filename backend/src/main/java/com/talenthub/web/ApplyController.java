package com.talenthub.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.talenthub.service.*;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ApplyController {
    private final JdbcTemplate jdbc;
    private final TenantDb tenant;
    private final ObjectMapper json;
    private final MailService mail;
    private final JwtEncoder encoder;
    private final Antivirus antivirus;
    private final StorageService storage;
    private final SkillDictionaryService skillsDict;
    private final String frontendUrl;
    private final long trackingTtlSeconds;

    public ApplyController(
            JdbcTemplate jdbc,
            TenantDb tenant,
            ObjectMapper json,
            MailService mail,
            JwtEncoder encoder,
            Antivirus antivirus,
            StorageService storage,
            SkillDictionaryService skillsDict,
            @Value("${app.frontend-url:http://localhost:5173}") String frontendUrl,
            @Value("${app.tracking-ttl-seconds:2592000}") long trackingTtlSeconds) {
        this.jdbc = jdbc;
        this.tenant = tenant;
        this.json = json;
        this.mail = mail;
        this.encoder = encoder;
        this.antivirus = antivirus;
        this.storage = storage;
        this.skillsDict = skillsDict;
        this.frontendUrl = frontendUrl.replaceAll("/+$", "");
        this.trackingTtlSeconds = trackingTtlSeconds;
    }

    @PostMapping("/api/v1/offers/{offer}/applications")
    Map<String, Object> apply(@PathVariable int offer, @RequestBody Map<String, Object> body) {
        String name = text(body, "name");
        String email = text(body, "email").toLowerCase(Locale.ROOT);
        String city = text(body, "city");
        String skills = text(body, "skills");
        String coverLetter = text(body, "cover_letter");
        String availability = text(body, "availability");
        String level = text(body, "level");
        String profileImportSource = text(body, "profile_import_source");
        if (coverLetter.length() > 10_000) throw error(HttpStatus.BAD_REQUEST, "Lettre de motivation trop longue (10 000 caractères max)");

        Integer expectedSalary = parseOptionalInt(body.get("salary") != null && !String.valueOf(body.get("salary")).isBlank() ? body.get("salary") : body.get("expected_salary"));
        String digits = text(body, "phone").replaceAll("\\D", "");
        double years;
        try { years = Double.parseDouble(text(body, "years")); }
        catch (NumberFormatException e) { throw error(HttpStatus.BAD_REQUEST, "Années d’expérience invalides"); }
        if (name.isEmpty() || !email.matches("\\S+@\\S+\\.\\S+") || digits.length() < 9 || !(years >= 0) || !Boolean.TRUE.equals(body.get("consent")))
            throw error(HttpStatus.BAD_REQUEST, "Champs ou consentement invalides");
        String phone = digits.substring(digits.length() - 9);

        var found = jdbc.queryForList(
            "SELECT company_id, location, min_years, salary_min, salary_max FROM offers WHERE id=? AND status='publiée' AND (closes_on IS NULL OR closes_on >= current_date)",
            offer);
        if (found.isEmpty()) throw error(HttpStatus.NOT_FOUND, "Offre introuvable");
        int company = (Integer) found.get(0).get("company_id");

        int expected = jdbc.queryForObject("SELECT COALESCE(jsonb_array_length(questions), 0) FROM offers WHERE id=?", Integer.class, offer);
        var answers = body.get("answers") instanceof List<?> list ? list : List.of();
        if (answers.size() != expected || answers.stream().anyMatch(a -> String.valueOf(a).isBlank() || String.valueOf(a).length() > 500))
            throw error(HttpStatus.BAD_REQUEST, "Répondez à toutes les questions de présélection");

        byte[] cv = null;
        String cvExt = "pdf";
        if (body.get("cv_file") instanceof String encoded && !encoded.isEmpty()) {
            if (encoded.length() > 7_000_000) throw error(HttpStatus.BAD_REQUEST, "CV supérieur à 5 Mo");
            try { cv = Base64.getDecoder().decode(encoded); }
            catch (IllegalArgumentException e) { throw error(HttpStatus.BAD_REQUEST, "CV invalide"); }
            if (CvReader.isPdf(cv)) cvExt = "pdf";
            else if (CvReader.isDocx(cv)) cvExt = "docx";
            else if (CvReader.isPng(cv)) cvExt = "png";
            else if (CvReader.isJpeg(cv)) cvExt = "jpg";
            else throw error(HttpStatus.BAD_REQUEST, "PDF, DOCX, PNG ou JPEG uniquement");
        }
        byte[] file = cv;
        String ext = cvExt;
        if (file != null) antivirus.check(file);

        String experiencesJson = toJson(body.get("experiences") instanceof List<?> l ? l : List.of());
        String educationsJson = toJson(body.get("educations") instanceof List<?> l ? l : List.of());
        String languagesJson = toJson(body.get("languages") instanceof List<?> l ? l : List.of());
        Map<String, String> synonyms = skillsDict.getSynonyms();

        Map<String, Object> created = tenant.in(company, db -> {
            // Quota E5 de candidatures mensuelles
            Integer maxApps = db.queryForObject("SELECT max_applications FROM companies WHERE id=?", Integer.class, company);
            if (maxApps != null) {
                Integer currentApps = db.queryForObject("SELECT count(*) FROM applications WHERE created_at >= date_trunc('month', now())", Integer.class);
                if (currentApps != null && currentApps >= maxApps) {
                    throw error(HttpStatus.CONFLICT, "Quota mensuel de candidatures atteint pour cette entreprise");
                }
            }

            if (db.queryForObject("SELECT count(*) FROM applications a JOIN candidates k ON k.id=a.candidate_id WHERE a.offer_id=? AND a.rejected_at IS NULL AND (k.email=? OR k.phone=?)", Integer.class, offer, email, phone) > 0)
                throw error(HttpStatus.CONFLICT, "Vous avez déjà une candidature active pour cette offre");

            // Sécurité : si l'e-mail existe déjà, on ne modifie JAMAIS les données personnelles existantes sur un envoi anonyme.
            // On signale potential_duplicate=true pour vérification par le recruteur.
            var existing = db.queryForList("SELECT id FROM candidates WHERE email=? AND anonymized_at IS NULL", Integer.class, email);
            boolean potentialDuplicate = !existing.isEmpty();
            Integer candidate;
            if (potentialDuplicate) {
                candidate = existing.get(0);
            } else {
                String safeAvail = availability.isEmpty() ? "immediate" : availability;
                String safeLevel = level.isEmpty() ? (years >= 6 ? "senior" : years >= 2 ? "confirme" : "junior") : level;
                String fingerprint = ElectronicSignatureService.sha256(name.toLowerCase(Locale.ROOT) + "|" + phone + "|" + city.toLowerCase(Locale.ROOT));
                candidate = db.queryForObject("""
                    INSERT INTO candidates(company_id,name,email,phone,fingerprint,city,availability,level,expected_salary,skills,experiences,educations,languages)
                    VALUES (?,?,?,?,?,?,?,?,?,string_to_array(?, ','),?::jsonb,?::jsonb,?::jsonb)
                    RETURNING id
                    """, Integer.class, company, name, email, phone, fingerprint, city, safeAvail, safeLevel, expectedSalary, skills, experiencesJson, educationsJson, languagesJson);
            }

            Integer stage = db.queryForObject("SELECT id FROM stages WHERE offer_id=? ORDER BY position LIMIT 1", Integer.class, offer);
            Integer id = db.queryForObject("""
                INSERT INTO applications(company_id,offer_id,candidate_id,stage_id,source,cover_letter,expected_salary,city,availability,level,profile_import_source,potential_duplicate)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id
                """, Integer.class, company, offer, candidate, stage, source(body),
                coverLetter.isEmpty() ? null : coverLetter, expectedSalary,
                city.isEmpty() ? null : city,
                availability.isEmpty() ? null : availability,
                level.isEmpty() ? null : level,
                profileImportSource.isEmpty() ? null : profileImportSource,
                potentialDuplicate);

            var criteria = db.query("SELECT label, weight, eliminatory FROM criteria WHERE offer_id=?",
                (rs, i) -> new Matching.Criterion(rs.getString(1), rs.getInt(2), rs.getBoolean(3)), offer);
            Integer salaryMin = (Integer) found.get(0).get("salary_min");
            Integer salaryMax = (Integer) found.get(0).get("salary_max");
            var result = Matching.matchV2(
                criteria,
                (Integer) found.get(0).get("min_years"),
                (String) found.get(0).get("location"),
                salaryMin,
                salaryMax,
                skills,
                years,
                city,
                expectedSalary,
                synonyms);
            db.update("INSERT INTO match_scores(company_id,application_id,total,detail,model_version) VALUES (?,?,?,?::jsonb,?)",
                company, id, result.total(), toJson(result), result.modelVersion());

            if (expected > 0) {
                db.update("INSERT INTO notes(company_id,application_id,body) SELECT ?, ?, 'Présélection : ' || string_agg(q.value || ' → ' || (?::jsonb ->> (q.n::int - 1)), ' | ' ORDER BY q.n) FROM offers o, jsonb_array_elements_text(o.questions) WITH ORDINALITY AS q(value, n) WHERE o.id=?",
                    company, id, toJson(answers), offer);
            }
            // règle de passage : fait avancer, sans jamais écarter un candidat
            Integer threshold = db.queryForObject("SELECT auto_advance_score FROM offers WHERE id=?", Integer.class, offer);
            if (threshold != null && result.total() >= threshold && result.knockout().isEmpty()) {
                var next = db.queryForList("SELECT id FROM stages WHERE offer_id=? AND id<>? ORDER BY position LIMIT 1", Integer.class, offer, stage);
                if (!next.isEmpty()) {
                    db.update("UPDATE applications SET stage_id=?, auto_advanced=true WHERE id=?", next.get(0), id);
                    db.update("INSERT INTO transitions(company_id,application_id,from_stage,to_stage) VALUES (?,?,?,?)", company, id, stage, next.get(0));
                    db.update("INSERT INTO audit_log(company_id,action,resource) VALUES (?,'passage automatique',?)", company, "application:" + id);
                }
            }
            if (file != null && !potentialDuplicate) {
                db.update("UPDATE candidates SET cv_key=? WHERE id=? AND cv_key IS NULL", storage.save(file, ext), candidate);
            }
            db.update("INSERT INTO consents(company_id,candidate_id,purpose,expires_at) SELECT ?,?,'recrutement', now() + retention_days * interval '1 day' FROM companies WHERE id=?", company, candidate, company);
            return Map.of("id", id, "potential_duplicate", potentialDuplicate);
        });

        var claims = JwtClaimsSet.builder()
            .id(UUID.randomUUID().toString())
            .subject(String.valueOf(created.get("id")))
            .claim("company", company)
            .claim("use", "tracking")
            .expiresAt(Instant.now().plusSeconds(trackingTtlSeconds))
            .build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        mail.send(company, (Integer) created.get("id"), "Candidature reçue", "Nous avons bien reçu votre candidature. Suivi : " + frontendUrl + "/#suivi/" + token);
        return Map.of("id", created.get("id"), "token", token, "potential_duplicate", created.get("potential_duplicate"));
    }

    private Integer parseOptionalInt(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).replaceAll("[^\\d]", "");
        if (s.isEmpty()) return null;
        try { return Integer.valueOf(s); }
        catch (NumberFormatException e) { throw error(HttpStatus.BAD_REQUEST, "Salaire invalide"); }
    }

    private String toJson(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    private static String source(Map<String, Object> body) {
        String value = text(body, "source");
        return value.matches("[\\p{L}\\p{N} _.-]{1,40}") ? value : "site carrière";
    }

    private static String text(Map<String, Object> body, String key) {
        Object v = body.get(key);
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }
}
