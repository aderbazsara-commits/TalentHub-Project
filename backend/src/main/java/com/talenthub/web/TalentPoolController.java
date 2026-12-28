package com.talenthub.web;

import com.talenthub.service.AuditService;
import com.talenthub.service.TenantDb;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** B6 : Viviers de talents — listes nommées et relances planifiées. */
@RestController
@RequestMapping("/api/v1")
public class TalentPoolController {
    private final TenantDb tenant;
    private final AuditService audit;

    public TalentPoolController(TenantDb tenant, AuditService audit) {
        this.tenant = tenant;
        this.audit = audit;
    }

    @GetMapping("/talent-lists")
    List<Map<String, Object>> lists(@AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> db.queryForList("""
            SELECT l.id, l.name, l.description, l.created_at, count(m.id) AS members_count
            FROM talent_lists l
            LEFT JOIN talent_list_members m ON m.list_id=l.id
            GROUP BY l.id ORDER BY l.id DESC
            """));
    }

    @PostMapping("/talent-lists")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Object> createList(@RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String name = body.getOrDefault("name", "").trim();
        if (name.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nom obligatoire");
        int company = company(jwt);
        Integer id = tenant.in(company, db -> db.queryForObject(
            "INSERT INTO talent_lists(company_id,name,description) VALUES (?,?,?) RETURNING id",
            Integer.class, company, name, body.getOrDefault("description", "")));
        audit.record(company, Integer.parseInt(jwt.getSubject()), "création liste vivier", "talent_list:" + id);
        return Map.of("ok", true, "id", id);
    }

    @PostMapping("/talent-lists/{listId}/members")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Boolean> addMember(@PathVariable int listId, @RequestBody Map<String, Integer> body, @AuthenticationPrincipal Jwt jwt) {
        Integer candidateId = body.get("candidate_id");
        if (candidateId == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "candidate_id manquant");
        int company = company(jwt);
        tenant.in(company, db -> db.update(
            "INSERT INTO talent_list_members(company_id,list_id,candidate_id) VALUES (?,?,?) ON CONFLICT (list_id,candidate_id) DO NOTHING",
            company, listId, candidateId));
        return Map.of("ok", true);
    }

    @GetMapping("/talent-lists/{listId}/members")
    List<Map<String, Object>> members(@PathVariable int listId, @AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> db.queryForList("""
            SELECT k.id, k.name, k.city, k.level, array_to_string(k.skills, ', ') AS skills
            FROM talent_list_members m
            JOIN candidates k ON k.id=m.candidate_id
            WHERE m.list_id=? AND k.anonymized_at IS NULL
            ORDER BY m.id DESC
            """, listId));
    }

    @GetMapping("/talent-reminders")
    List<Map<String, Object>> reminders(@AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> db.queryForList("""
            SELECT r.id, r.candidate_id, k.name AS candidate_name, r.remind_at, r.note, r.status
            FROM talent_reminders r
            JOIN candidates k ON k.id=r.candidate_id
            ORDER BY r.remind_at ASC
            """));
    }

    @PostMapping("/talent-reminders")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Object> createReminder(@RequestBody Map<String, Object> body, @AuthenticationPrincipal Jwt jwt) {
        Integer candidateId = body.get("candidate_id") instanceof Number n ? n.intValue() : null;
        String note = String.valueOf(body.getOrDefault("note", "")).trim();
        String when = String.valueOf(body.getOrDefault("remind_at", ""));
        if (candidateId == null || note.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Candidat et note obligatoires");
        OffsetDateTime remindAt;
        try { remindAt = OffsetDateTime.parse(when); }
        catch (DateTimeParseException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Date remind_at invalide (ISO-8601)"); }
        int company = company(jwt);
        int owner = Integer.parseInt(jwt.getSubject());
        Integer id = tenant.in(company, db -> db.queryForObject(
            "INSERT INTO talent_reminders(company_id,candidate_id,owner_id,remind_at,note) VALUES (?,?,?,?,?) RETURNING id",
            Integer.class, company, candidateId, owner, remindAt, note));
        return Map.of("ok", true, "id", id);
    }

    @PatchMapping("/talent-reminders/{id}")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Boolean> updateReminder(@PathVariable int id, @RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String status = body.getOrDefault("status", "");
        if (!Set.of("a_faire", "envoye", "annule").contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Statut invalide");
        }
        int changed = tenant.in(company(jwt), db -> db.update("UPDATE talent_reminders SET status=? WHERE id=?", status, id));
        if (changed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Relance introuvable");
        return Map.of("ok", true);
    }

    private static int company(Jwt jwt) { return ((Number) jwt.getClaim("company")).intValue(); }
}
