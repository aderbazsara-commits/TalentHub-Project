package com.talenthub.web;

import com.talenthub.service.*;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Suivi candidat, notes internes (@mentions, pièces jointes), fil d'activité, vivier et recherche à facettes. */
@RestController
@RequestMapping("/api/v1")
public class FollowUpController {
    private static final Pattern MENTION = Pattern.compile("@([\\w.+-]+@[\\w.-]+)");

    private final TenantDb tenant;
    private final JwtDecoder decoder;
    private final JwtEncoder encoder;
    private final SearchService searchService;
    private final StorageService storage;
    private final Antivirus antivirus;
    private final AuditService audit;

    public FollowUpController(
            TenantDb tenant,
            JwtDecoder decoder,
            JwtEncoder encoder,
            SearchService searchService,
            StorageService storage,
            Antivirus antivirus,
            AuditService audit) {
        this.tenant = tenant;
        this.decoder = decoder;
        this.encoder = encoder;
        this.searchService = searchService;
        this.storage = storage;
        this.antivirus = antivirus;
        this.audit = audit;
    }

    @PostMapping("/tracking")
    Map<String, Object> track(@RequestBody Map<String, String> body) {
        Jwt jwt;
        try { jwt = decoder.decode(body.getOrDefault("token", "")); }
        catch (JwtException | IllegalArgumentException e) { throw error(HttpStatus.UNAUTHORIZED, "Lien invalide ou expiré"); }
        if (!"tracking".equals(jwt.getClaimAsString("use"))) throw error(HttpStatus.UNAUTHORIZED, "Lien invalide");
        return tenant.in(company(jwt), db -> db.queryForMap("SELECT o.title, CASE WHEN a.rejected_at IS NULL THEN s.label ELSE 'Non retenue' END AS stage FROM applications a JOIN offers o ON o.id=a.offer_id JOIN stages s ON s.id=a.stage_id WHERE a.id=?", Integer.parseInt(jwt.getSubject())));
    }

    @GetMapping("/applications/{id}/notes")
    List<Map<String, Object>> notes(@PathVariable int id, @AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> db.queryForList("""
            SELECT n.id, n.body, n.mentions, n.created_at, u.email,
                   (SELECT json_agg(json_build_object('id', a.id, 'file_name', a.file_name, 'size_bytes', a.size_bytes))
                    FROM note_attachments a WHERE a.note_id=n.id) AS attachments
            FROM notes n LEFT JOIN users u ON u.id=n.author_id
            WHERE n.application_id=? ORDER BY n.id
            """, id));
    }

    @PostMapping("/applications/{id}/notes")
    Map<String, Object> addNote(@PathVariable int id, @RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String text = body.getOrDefault("body", "").trim();
        if (text.isEmpty() || text.length() > 2000) throw error(HttpStatus.BAD_REQUEST, "Note vide ou trop longue");
        int company = company(jwt);
        int author = Integer.parseInt(jwt.getSubject());
        Integer noteId = tenant.in(company, db -> {
            if (db.queryForObject("SELECT count(*) FROM applications WHERE id=?", Integer.class, id) == 0)
                throw error(HttpStatus.NOT_FOUND, "Candidature introuvable");
            var mentionedEmails = new ArrayList<String>();
            var m = MENTION.matcher(text);
            while (m.find()) mentionedEmails.add(m.group(1).toLowerCase(Locale.ROOT));
            Integer[] mentionIds = new Integer[0];
            if (!mentionedEmails.isEmpty()) {
                List<Integer> found = new ArrayList<>();
                for (String email : mentionedEmails) {
                    found.addAll(db.queryForList("SELECT id FROM users WHERE lower(email)=?", Integer.class, email));
                }
                mentionIds = found.stream().distinct().toArray(Integer[]::new);
            }
            return db.queryForObject(
                "INSERT INTO notes(company_id,application_id,author_id,body,mentions) VALUES (?,?,?,?,?) RETURNING id",
                Integer.class, company, id, author, text, mentionIds.length == 0 ? null : mentionIds);
        });
        audit.record(company, author, "ajout de note", "application:" + id);
        return Map.of("ok", true, "id", noteId);
    }

    /** B7 : Pièce jointe chiffrée (analysée antivirus) sur une note. */
    @PostMapping("/applications/{id}/notes/{noteId}/attachment")
    Map<String, Object> attach(@PathVariable int id, @PathVariable int noteId, @RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String fileName = body.getOrDefault("file_name", "piece.pdf").replaceAll("[^\\p{L}\\p{N}._-]", "_");
        String encoded = body.getOrDefault("content", "");
        if (encoded.isEmpty() || encoded.length() > 7_000_000) throw error(HttpStatus.BAD_REQUEST, "Fichier absent ou supérieur à 5 Mo");
        byte[] data;
        try { data = Base64.getDecoder().decode(encoded); }
        catch (IllegalArgumentException e) { throw error(HttpStatus.BAD_REQUEST, "Fichier base64 invalide"); }
        antivirus.check(data);
        String ext = fileName.contains(".") ? fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "pdf";
        if (!ext.matches("(pdf|docx|png|jpg|txt)")) ext = "pdf";
        String key = storage.save(data, ext);
        int company = company(jwt);
        Integer attId = tenant.in(company, db -> {
            if (db.queryForObject("SELECT count(*) FROM notes WHERE id=? AND application_id=?", Integer.class, noteId, id) == 0)
                throw error(HttpStatus.NOT_FOUND, "Note introuvable");
            return db.queryForObject(
                "INSERT INTO note_attachments(company_id,note_id,file_name,content_type,storage_key,size_bytes) VALUES (?,?,?,?,?,?) RETURNING id",
                Integer.class, company, noteId, fileName, body.getOrDefault("content_type", "application/octet-stream"), key, (long) data.length);
        });
        audit.record(company, Integer.parseInt(jwt.getSubject()), "pièce jointe ajoutée", "note:" + noteId);
        return Map.of("ok", true, "id", attId);
    }

    @GetMapping("/attachments/{attId}/link")
    Map<String, String> attachmentLink(@PathVariable int attId, @AuthenticationPrincipal Jwt jwt) {
        int company = company(jwt);
        String key = tenant.in(company, db -> {
            var rows = db.queryForList("SELECT storage_key FROM note_attachments WHERE id=?", String.class, attId);
            if (rows.isEmpty()) throw error(HttpStatus.NOT_FOUND, "Pièce jointe introuvable");
            return rows.get(0);
        });
        var claims = JwtClaimsSet.builder().subject(key).claim("use", "file").expiresAt(Instant.now().plusSeconds(300)).build();
        return Map.of("url", "/api/v1/files/" + encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue());
    }

    /** B7 : Fil d'activité unifié d'une candidature. */
    @GetMapping("/applications/{id}/activity")
    List<Map<String, Object>> activity(@PathVariable int id, @AuthenticationPrincipal Jwt jwt) {
        int company = company(jwt);
        return tenant.in(company, db -> {
            if (db.queryForObject("SELECT count(*) FROM applications WHERE id=?", Integer.class, id) == 0)
                throw error(HttpStatus.NOT_FOUND, "Candidature introuvable");
            return db.queryForList("""
                SELECT 'transition' AS type, t.created_at, u.email AS actor,
                       COALESCE(sf.label, 'Création') || ' → ' || COALESCE(st.label, '?') AS detail
                  FROM transitions t
                  LEFT JOIN users u ON u.id=t.actor_id
                  LEFT JOIN stages sf ON sf.id=t.from_stage
                  LEFT JOIN stages st ON st.id=t.to_stage
                  WHERE t.application_id=?
                UNION ALL
                SELECT 'note' AS type, n.created_at, u.email AS actor, n.body AS detail
                  FROM notes n LEFT JOIN users u ON u.id=n.author_id WHERE n.application_id=?
                UNION ALL
                SELECT 'message' AS type, m.created_at, m.recipient AS actor, COALESCE(m.delivery_status,'') || ' : ' || COALESCE(m.rendered,'') AS detail
                  FROM messages m WHERE m.application_id=?
                UNION ALL
                SELECT 'interview' AS type, i.created_at, NULL AS actor, 'Entretien : ' || i.status AS detail
                  FROM interviews i WHERE i.application_id=?
                UNION ALL
                SELECT 'vote' AS type, d.created_at, u.email AS actor, d.vote || COALESCE(' — ' || d.comment, '') AS detail
                  FROM decision_votes d LEFT JOIN users u ON u.id=d.user_id WHERE d.application_id=?
                ORDER BY created_at DESC
                LIMIT 100
                """, id, id, id, id, id);
        });
    }

    /** E3 : Consultation individuelle d'un profil candidat tracée dans le journal d'audit. */
    @GetMapping("/candidates/{id}")
    Map<String, Object> profile(@PathVariable int id, @AuthenticationPrincipal Jwt jwt) {
        int company = company(jwt);
        var result = tenant.in(company, db -> {
            var rows = db.queryForList("""
                SELECT id, name, email, phone, city, availability, level, expected_salary,
                       array_to_string(skills, ', ') AS skills,
                       array_to_string(talent_tags, ', ') AS tags,
                       experiences::text AS experiences,
                       educations::text AS educations,
                       languages::text AS languages,
                       created_at
                FROM candidates WHERE id=? AND anonymized_at IS NULL
                """, id);
            if (rows.isEmpty()) throw error(HttpStatus.NOT_FOUND, "Candidat introuvable");
            return rows.get(0);
        });
        audit.record(company, Integer.parseInt(jwt.getSubject()), "consultation de profil", "candidate:" + id);
        return result;
    }

    @GetMapping("/candidates")
    List<Map<String, Object>> search(@RequestParam(defaultValue = "") String q, @AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> db.queryForList(
            "SELECT id, name, city, availability, level, array_to_string(skills, ', ') AS skills, array_to_string(talent_tags, ', ') AS tags FROM candidates WHERE anonymized_at IS NULL AND concat_ws(' ', name, city, array_to_string(skills, ' '), array_to_string(talent_tags, ' ')) ILIKE ? ORDER BY id DESC LIMIT 50",
            "%" + q + "%"));
    }

    /** C5 : Recherche plein texte avec facettes, pagination et tri (isolée RLS). */
    @GetMapping("/candidates/search")
    Map<String, Object> facetedSearch(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "") String city,
            @RequestParam(defaultValue = "") String availability,
            @RequestParam(defaultValue = "") String level,
            @RequestParam(defaultValue = "") String skill,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "recent") String sort,
            @AuthenticationPrincipal Jwt jwt) {
        return searchService.searchCandidates(company(jwt), q, city, availability, level, skill, page, size, sort);
    }

    @PutMapping("/candidates/{id}/tags")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Boolean> tag(@PathVariable int id, @RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        int changed = tenant.in(company(jwt), db -> db.update("UPDATE candidates SET talent_tags=string_to_array(?, ',') WHERE id=? AND anonymized_at IS NULL", body.getOrDefault("tags", ""), id));
        if (changed == 0) throw error(HttpStatus.NOT_FOUND, "Candidat introuvable");
        return Map.of("ok", true);
    }

    private static int company(Jwt jwt) { return ((Number) jwt.getClaim("company")).intValue(); }
    private static ResponseStatusException error(HttpStatus status, String message) { return new ResponseStatusException(status, message); }
}
