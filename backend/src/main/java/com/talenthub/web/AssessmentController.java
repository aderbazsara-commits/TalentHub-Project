package com.talenthub.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.talenthub.service.AuditService;
import com.talenthub.service.ElectronicSignatureService;
import com.talenthub.service.TenantDb;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Tests en ligne (QCM, exercices de code, questions ouvertes), décision collégiale, modèles d'offre et signature électronique. */
@RestController
@RequestMapping("/api/v1")
public class AssessmentController {
    record Question(String question, List<String> choices, String answer, String language, String starter_code) {}
    record NewTest(int minutes, String kind, List<Question> questions) {}
    record Submission(String token, List<String> answers) {}
    record Decision(String token, Boolean accept) {}
    record VotePayload(String vote, String comment) {}

    private final TenantDb tenant;
    private final ObjectMapper json;
    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final ElectronicSignatureService signatureService;
    private final AuditService audit;

    public AssessmentController(
            TenantDb tenant,
            ObjectMapper json,
            JwtEncoder encoder,
            JwtDecoder decoder,
            ElectronicSignatureService signatureService,
            AuditService audit) {
        this.tenant = tenant;
        this.json = json;
        this.encoder = encoder;
        this.decoder = decoder;
        this.signatureService = signatureService;
        this.audit = audit;
    }

    @PostMapping("/applications/{id}/tests")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, String> create(@PathVariable int id, @RequestBody NewTest test, @AuthenticationPrincipal Jwt jwt) {
        if (test.minutes() < 1 || test.minutes() > 240 || test.questions() == null || test.questions().isEmpty())
            throw error(HttpStatus.BAD_REQUEST, "Durée ou questions invalides");
        String kind = (test.kind() != null && Set.of("qcm", "code", "ouverte").contains(test.kind())) ? test.kind() : "qcm";
        return tenant.in(company(jwt), db -> {
            var offer = db.queryForList("SELECT offer_id FROM applications WHERE id=?", Integer.class, id);
            if (offer.isEmpty()) throw error(HttpStatus.NOT_FOUND, "Candidature introuvable");
            Integer testId = db.queryForObject("INSERT INTO tests(company_id,offer_id,kind,content,minutes) VALUES (?,?,?,?::jsonb,?) RETURNING id",
                Integer.class, company(jwt), offer.get(0), kind, write(test.questions()), test.minutes());
            Integer attempt = db.queryForObject("INSERT INTO test_attempts(company_id,test_id,application_id) VALUES (?,?,?) RETURNING id",
                Integer.class, company(jwt), testId, id);
            return Map.of("token", sign(attempt, company(jwt), "test"));
        });
    }

    @GetMapping("/applications/{id}/tests")
    List<Map<String, Object>> results(@PathVariable int id, @AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> db.queryForList(
            "SELECT ta.id, t.kind, ta.score, ta.submitted_at, ta.answers::text AS answers FROM test_attempts ta JOIN tests t ON t.id=ta.test_id WHERE ta.application_id=? ORDER BY ta.id", id));
    }

    @PatchMapping("/attempts/{id}")
    Map<String, Boolean> grade(@PathVariable int id, @RequestBody Map<String, Integer> body, @AuthenticationPrincipal Jwt jwt) {
        Integer score = body.get("score");
        if (score == null || score < 0 || score > 100) throw error(HttpStatus.BAD_REQUEST, "Score de 0 à 100");
        int changed = tenant.in(company(jwt), db -> db.update("UPDATE test_attempts SET score=? WHERE id=? AND submitted_at IS NOT NULL", score, id));
        if (changed == 0) throw error(HttpStatus.NOT_FOUND, "Test non remis");
        return Map.of("ok", true);
    }

    @PostMapping("/tests/start")
    Map<String, Object> start(@RequestBody Submission body) {
        Jwt jwt = read(body.token(), "test");
        int id = Integer.parseInt(jwt.getSubject());
        return tenant.in(company(jwt), db -> {
            db.update("UPDATE test_attempts SET started_at=COALESCE(started_at, now()) WHERE id=?", id);
            var row = db.queryForMap("SELECT t.kind, t.content::text AS content, a.started_at + t.minutes * interval '1 minute' AS deadline, a.submitted_at FROM test_attempts a JOIN tests t ON t.id=a.test_id WHERE a.id=?", id);
            row.put("questions", questions((String) row.remove("content")).stream()
                .map(q -> new Question(q.question(), q.choices(), null, q.language(), q.starter_code())).toList());
            return row;
        });
    }

    @PostMapping("/tests/submit")
    Map<String, Boolean> submit(@RequestBody Submission body) {
        Jwt jwt = read(body.token(), "test");
        int id = Integer.parseInt(jwt.getSubject());
        return tenant.in(company(jwt), db -> {
            var rows = db.queryForList("SELECT t.kind, t.content::text AS content FROM test_attempts a JOIN tests t ON t.id=a.test_id WHERE a.id=? AND a.submitted_at IS NULL AND now() <= a.started_at + (t.minutes + 1) * interval '1 minute' FOR UPDATE OF a", id);
            if (rows.isEmpty()) throw error(HttpStatus.CONFLICT, "Test déjà remis ou temps écoulé");
            String kind = String.valueOf(rows.get(0).get("kind"));
            var questions = questions((String) rows.get(0).get("content"));
            var answers = body.answers() == null ? List.<String>of() : body.answers();
            Integer score = null;
            if (!"ouverte".equals(kind) && questions.stream().allMatch(q -> q.answer() != null && !q.answer().isBlank())) {
                int good = 0;
                for (int i = 0; i < Math.min(answers.size(), questions.size()); i++) {
                    String expected = questions.get(i).answer().trim();
                    String given = String.valueOf(answers.get(i)).trim();
                    if ("code".equals(kind) ? given.contains(expected) : expected.equalsIgnoreCase(given)) good++;
                }
                score = Math.round(100f * good / questions.size());
            }
            db.update("UPDATE test_attempts SET answers=?::jsonb, score=?, submitted_at=now() WHERE id=?", write(answers), score, id);
            return Map.of("ok", true);
        });
    }

    /** D6 : Décision collégiale (vote et synthèse). */
    @GetMapping("/applications/{id}/votes")
    Map<String, Object> votes(@PathVariable int id, @AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> {
            var rows = db.queryForList("""
                SELECT d.vote, d.comment, d.created_at, u.email
                FROM decision_votes d JOIN users u ON u.id=d.user_id
                WHERE d.application_id=? ORDER BY d.id
                """, id);
            long fav = rows.stream().filter(r -> "Favorable".equals(r.get("vote"))).count();
            long defav = rows.stream().filter(r -> "Défavorable".equals(r.get("vote"))).count();
            String consensus = rows.isEmpty() ? "en_attente" : (defav > 0 ? "divisé" : (fav == rows.size() ? "approuvé" : "réservé"));
            return Map.of("votes", rows, "consensus", consensus);
        });
    }

    @PostMapping("/applications/{id}/votes")
    Map<String, Object> castVote(@PathVariable int id, @RequestBody VotePayload body, @AuthenticationPrincipal Jwt jwt) {
        if (body.vote() == null || !Set.of("Favorable", "Réservé", "Défavorable").contains(body.vote()))
            throw error(HttpStatus.BAD_REQUEST, "Vote invalide (Favorable, Réservé, Défavorable)");
        int company = company(jwt);
        int user = Integer.parseInt(jwt.getSubject());
        tenant.in(company, db -> {
            if (db.queryForObject("SELECT count(*) FROM applications WHERE id=?", Integer.class, id) == 0)
                throw error(HttpStatus.NOT_FOUND, "Candidature introuvable");
            db.update("""
                INSERT INTO decision_votes(company_id,application_id,user_id,vote,comment)
                VALUES (?,?,?,?,?)
                ON CONFLICT (application_id, user_id) DO UPDATE SET vote=EXCLUDED.vote, comment=EXCLUDED.comment, created_at=now()
                """, company, id, user, body.vote(), body.comment() == null ? "" : body.comment());
            return true;
        });
        audit.record(company, user, "vote décision collégiale", "application:" + id + " -> " + body.vote());
        return votes(id, jwt);
    }

    /** D6 : Modèles de lettre d'offre d'embauche par entreprise. */
    @GetMapping("/job-offer-templates")
    List<Map<String, Object>> offerTemplates(@AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> db.queryForList("SELECT id, name, body FROM job_offer_templates ORDER BY name"));
    }

    @PutMapping("/job-offer-templates/{name}")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Boolean> saveOfferTemplate(@PathVariable String name, @RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String text = body.getOrDefault("body", "").trim();
        if (name.isBlank() || text.isEmpty()) throw error(HttpStatus.BAD_REQUEST, "Nom et contenu obligatoires");
        int company = company(jwt);
        tenant.in(company, db -> {
            db.update("DELETE FROM job_offer_templates WHERE name=?", name);
            return db.update("INSERT INTO job_offer_templates(company_id,name,body) VALUES (?,?,?)", company, name, text);
        });
        return Map.of("ok", true);
    }

    @PostMapping("/applications/{id}/job-offer")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Object> propose(@PathVariable int id, @RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String salary = body.getOrDefault("salary", ""), date = body.getOrDefault("start_date", "");
        String provider = body.getOrDefault("provider", "interne");
        if (!salary.matches("\\d{3,7}") || !date.matches("\\d{4}-\\d{2}-\\d{2}"))
            throw error(HttpStatus.BAD_REQUEST, "Salaire ou date invalide");
        int company = company(jwt);
        var created = tenant.in(company, db -> {
            var rows = db.queryForList("SELECT k.name, o.title FROM applications a JOIN candidates k ON k.id=a.candidate_id JOIN offers o ON o.id=a.offer_id WHERE a.id=? AND a.rejected_at IS NULL", id);
            if (rows.isEmpty()) throw error(HttpStatus.NOT_FOUND, "Candidature introuvable ou refusée");
            String templateName = body.getOrDefault("template", "");
            String templateBody = "Bonjour {{nom}}, nous vous proposons le poste {{offre}} à compter du {{date}}, avec un salaire mensuel de {{salaire}} MAD.";
            if (!templateName.isBlank()) {
                var tpl = db.queryForList("SELECT body FROM job_offer_templates WHERE name=? ORDER BY id DESC LIMIT 1", String.class, templateName);
                if (!tpl.isEmpty()) templateBody = tpl.get(0);
            }
            String text = templateBody
                .replace("{{nom}}", String.valueOf(rows.get(0).get("name")))
                .replace("{{offre}}", String.valueOf(rows.get(0).get("title")))
                .replace("{{date}}", date)
                .replace("{{salaire}}", salary);
            var env = signatureService.createEnvelope(text, provider);
            Integer offer = db.queryForObject(
                "INSERT INTO job_offers(company_id,application_id,body,signature_status,envelope_id,provider,document_sha256) VALUES (?,?,?,'à envoyer',?,?,?) RETURNING id",
                Integer.class, company, id, text, env.envelopeId(), env.provider(), env.sha256());
            return Map.of("id", offer, "envelope_id", env.envelopeId(), "sha256", env.sha256());
        });
        audit.record(company, Integer.parseInt(jwt.getSubject()), "envoi promesse d'embauche", "job_offer:" + created.get("id"));
        return Map.of(
            "token", sign((Integer) created.get("id"), company, "job-offer"),
            "envelope_id", created.get("envelope_id"),
            "sha256", created.get("sha256"));
    }

    @PostMapping("/job-offers/view")
    Map<String, Object> view(@RequestBody Decision body) {
        Jwt jwt = read(body.token(), "job-offer");
        return tenant.in(company(jwt), db -> db.queryForMap(
            "SELECT body, signature_status, envelope_id, provider, document_sha256, signed_at FROM job_offers WHERE id=?", Integer.parseInt(jwt.getSubject())));
    }

    @PostMapping("/job-offers/decide")
    Map<String, Boolean> decide(@RequestBody Decision body) {
        Jwt jwt = read(body.token(), "job-offer");
        if (body.accept() == null) throw error(HttpStatus.BAD_REQUEST, "Décision manquante");
        int comp = company(jwt);
        int offerId = Integer.parseInt(jwt.getSubject());
        int changed = tenant.in(comp, db -> db.update(
            "UPDATE job_offers SET signature_status=?, signed_at=CASE WHEN ? THEN now() ELSE NULL END WHERE id=? AND signature_status='à envoyer'",
            body.accept() ? "acceptée" : "refusée", body.accept(), offerId));
        if (changed == 0) throw error(HttpStatus.CONFLICT, "Réponse déjà enregistrée");
        audit.record(comp, null, body.accept() ? "promesse acceptée" : "promesse refusée", "job_offer:" + offerId);
        return Map.of("ok", true);
    }

    private String sign(int subject, int company, String use) {
        var claims = JwtClaimsSet.builder().id(UUID.randomUUID().toString()).subject(String.valueOf(subject))
            .claim("company", company).claim("use", use).expiresAt(Instant.now().plusSeconds(604800)).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private Jwt read(String token, String use) {
        try {
            Jwt jwt = decoder.decode(token);
            if (use.equals(jwt.getClaimAsString("use"))) return jwt;
        } catch (JwtException | IllegalArgumentException e) {
            throw error(HttpStatus.UNAUTHORIZED, "Lien invalide ou expiré");
        }
        throw error(HttpStatus.UNAUTHORIZED, "Lien invalide");
    }

    private List<Question> questions(String content) {
        try { return List.of(json.readValue(content, Question[].class)); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    private String write(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    private static int company(Jwt jwt) { return ((Number) jwt.getClaim("company")).intValue(); }
    private static ResponseStatusException error(HttpStatus status, String message) { return new ResponseStatusException(status, message); }
}
