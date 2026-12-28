package com.talenthub.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.talenthub.service.AuditService;
import com.talenthub.service.TenantDb;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Détection de doublons (email, téléphone, empreinte, nom) et fusion réversible avec snapshot. */
@RestController
@RequestMapping("/api/v1")
public class DuplicateController {
    private final TenantDb tenant;
    private final AuditService audit;
    private final ObjectMapper json;

    public DuplicateController(TenantDb tenant, AuditService audit, ObjectMapper json) {
        this.tenant = tenant;
        this.audit = audit;
        this.json = json;
    }

    @GetMapping("/duplicates")
    List<Map<String, Object>> duplicates(@AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> db.queryForList("""
            SELECT a.id AS keep, a.name AS keep_name, b.id AS source, b.name AS source_name,
                   CASE
                     WHEN a.fingerprint IS NOT NULL AND a.fingerprint = b.fingerprint THEN 'empreinte'
                     WHEN a.phone IS NOT NULL AND a.phone = b.phone THEN 'téléphone'
                     ELSE 'nom'
                   END AS reason
            FROM candidates a
            JOIN candidates b ON a.id < b.id AND (
                (a.phone IS NOT NULL AND a.phone = b.phone)
                OR (a.fingerprint IS NOT NULL AND a.fingerprint = b.fingerprint)
                OR lower(a.name) = lower(b.name)
            )
            WHERE a.anonymized_at IS NULL AND b.anonymized_at IS NULL
            LIMIT 50
            """));
    }

    /** Déplace candidatures et consentements avec snapshot permettant l'annulation (unmerge). */
    @PostMapping("/candidates/{id}/merge")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Boolean> merge(@PathVariable int id, @RequestBody Map<String, Integer> body, @AuthenticationPrincipal Jwt jwt) {
        Integer source = body.get("source_id");
        if (source == null || source == id) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Profil source invalide");
        int company = company(jwt);
        int actor = Integer.parseInt(jwt.getSubject());
        tenant.in(company, db -> {
            if (db.queryForList("SELECT id FROM candidates WHERE id IN (?,?) AND anonymized_at IS NULL FOR UPDATE", id, source).size() != 2)
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Candidat introuvable");
            var srcRow = db.queryForMap("SELECT name, email, phone, fingerprint, cv_key, city, availability, level, expected_salary, array_to_string(skills, ',') AS skills, array_to_string(talent_tags, ',') AS tags FROM candidates WHERE id=?", source);
            var movedApps = db.queryForList("SELECT id FROM applications WHERE candidate_id=?", Integer.class, source);
            var movedConsents = db.queryForList("SELECT id FROM consents WHERE candidate_id=?", Integer.class, source);
            Map<String, Object> snapshot = new LinkedHashMap<>();
            snapshot.put("source_profile", srcRow);
            snapshot.put("moved_application_ids", movedApps);
            snapshot.put("moved_consent_ids", movedConsents);
            String snapshotJson;
            try { snapshotJson = json.writeValueAsString(snapshot); }
            catch (JsonProcessingException e) { throw new IllegalStateException(e); }

            // une seule candidature active par offre
            db.update("UPDATE applications SET rejected_at=now(), rejection_reason='doublon fusionné' WHERE candidate_id=? AND rejected_at IS NULL AND offer_id IN (SELECT offer_id FROM applications WHERE candidate_id=? AND rejected_at IS NULL)", source, id);
            db.update("UPDATE applications SET candidate_id=? WHERE candidate_id=?", id, source);
            db.update("UPDATE consents SET candidate_id=? WHERE candidate_id=?", id, source);
            db.update("UPDATE candidates t SET cv_key=COALESCE(t.cv_key, s.cv_key) FROM candidates s WHERE t.id=? AND s.id=?", id, source);
            db.update("UPDATE candidates SET merged_into=?, merged_snapshot=?::jsonb, cv_key=NULL, name=NULL, email=NULL, phone=NULL, skills=NULL, talent_tags=NULL, anonymized_at=now() WHERE id=?",
                id, snapshotJson, source);
            return true;
        });
        audit.record(company, actor, "fusion de profils", "candidate:" + source + " -> " + id);
        return Map.of("ok", true);
    }

    /** Annule une fusion à partir du snapshot conservé sur le profil source. */
    @PostMapping("/candidates/{sourceId}/unmerge")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Boolean> unmerge(@PathVariable int sourceId, @AuthenticationPrincipal Jwt jwt) {
        int company = company(jwt);
        int actor = Integer.parseInt(jwt.getSubject());
        tenant.in(company, db -> {
            var rows = db.queryForList("SELECT merged_into, merged_snapshot::text AS snap FROM candidates WHERE id=? AND merged_into IS NOT NULL AND merged_snapshot IS NOT NULL FOR UPDATE", sourceId);
            if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Aucune fusion réversible pour ce profil");
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> snap = json.readValue((String) rows.get(0).get("snap"), Map.class);
                @SuppressWarnings("unchecked")
                Map<String, Object> profile = (Map<String, Object>) snap.get("source_profile");
                @SuppressWarnings("unchecked")
                List<Integer> appIds = (List<Integer>) snap.getOrDefault("moved_application_ids", List.of());
                @SuppressWarnings("unchecked")
                List<Integer> consentIds = (List<Integer>) snap.getOrDefault("moved_consent_ids", List.of());

                db.update("""
                    UPDATE candidates
                    SET name=?, email=?, phone=?, fingerprint=?, cv_key=?, city=?, availability=?, level=?, expected_salary=?,
                        skills=CASE WHEN ? IS NULL OR ?='' THEN NULL ELSE string_to_array(?, ',') END,
                        talent_tags=CASE WHEN ? IS NULL OR ?='' THEN NULL ELSE string_to_array(?, ',') END,
                        merged_into=NULL, merged_snapshot=NULL, anonymized_at=NULL
                    WHERE id=?
                    """,
                    profile.get("name"), profile.get("email"), profile.get("phone"), profile.get("fingerprint"),
                    profile.get("cv_key"), profile.get("city"), profile.get("availability"), profile.get("level"), profile.get("expected_salary"),
                    profile.get("skills"), profile.get("skills"), profile.get("skills"),
                    profile.get("tags"), profile.get("tags"), profile.get("tags"),
                    sourceId);
                for (Integer appId : appIds) {
                    db.update("UPDATE applications SET candidate_id=? WHERE id=?", sourceId, appId);
                }
                for (Integer cId : consentIds) {
                    db.update("UPDATE consents SET candidate_id=? WHERE id=?", sourceId, cId);
                }
            } catch (JsonProcessingException e) {
                throw new IllegalStateException(e);
            }
            return true;
        });
        audit.record(company, actor, "annulation de fusion", "candidate:" + sourceId);
        return Map.of("ok", true);
    }

    private static int company(Jwt jwt) { return ((Number) jwt.getClaim("company")).intValue(); }
}
