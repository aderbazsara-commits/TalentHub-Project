package com.talenthub.web;

import com.talenthub.service.CalDavService;
import com.talenthub.service.Calendar;
import com.talenthub.service.TenantDb;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class InterviewController {
    record Plan(List<String> starts, int minutes, String video_url, List<Integer> participants, String timezone, Boolean auto_video) {}
    record Link(String token, Integer slot_id) {}
    record CalDavConnection(String server_url, String calendar_path, String username, String password, String timezone) {}

    private final TenantDb tenant;
    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final CalDavService calDav;
    private final String jitsiBase;

    public InterviewController(
            TenantDb tenant,
            JwtEncoder encoder,
            JwtDecoder decoder,
            CalDavService calDav,
            @Value("${app.video.jitsi-base:https://meet.jit.si}") String jitsiBase) {
        this.tenant = tenant;
        this.encoder = encoder;
        this.decoder = decoder;
        this.calDav = calDav;
        this.jitsiBase = jitsiBase.replaceAll("/+$", "");
    }

    @GetMapping("/users")
    List<Map<String, Object>> users(@AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> db.queryForList("SELECT id, email, timezone FROM users ORDER BY email"));
    }

    @PostMapping("/calendar")
    Map<String, Integer> importCalendar(@RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        int user = Integer.parseInt(jwt.getSubject());
        var events = Calendar.parse(body.getOrDefault("ics", ""));
        return tenant.in(company(jwt), db -> {
            db.update("DELETE FROM busy WHERE user_id=? AND source='ics'", user);
            for (var e : events) {
                db.update("INSERT INTO busy(company_id,user_id,starts_at,ends_at,external_uid,sequence_num,source) VALUES (?,?,?,?,?,?,'ics')",
                    company(jwt), user, e.start(), e.end(), e.uid(), e.sequence());
            }
            return Map.of("imported", events.size());
        });
    }

    /** D2 : Configure une connexion CalDAV bidirectionnelle pour l'utilisateur. */
    @PostMapping("/calendar/connections")
    Map<String, Object> addConnection(@RequestBody CalDavConnection conn, @AuthenticationPrincipal Jwt jwt) {
        if (conn.server_url() == null || !(conn.server_url().startsWith("https://") || conn.server_url().startsWith("http://localhost"))) {
            throw error(HttpStatus.BAD_REQUEST, "URL CalDAV invalide (https requis)");
        }
        String tz = conn.timezone() == null || conn.timezone().isBlank() ? "Africa/Casablanca" : conn.timezone();
        try { ZoneId.of(tz); } catch (Exception e) { throw error(HttpStatus.BAD_REQUEST, "Fuseau horaire invalide"); }
        int company = company(jwt);
        int user = Integer.parseInt(jwt.getSubject());
        Integer id = tenant.in(company, db -> db.queryForObject(
            "INSERT INTO calendar_connections(company_id,user_id,provider,server_url,calendar_path,username,secret_encrypted,timezone) VALUES (?,?,'caldav',?,?,?,?,?) RETURNING id",
            Integer.class, company, user, conn.server_url(), conn.calendar_path(), conn.username(), conn.password(), tz));
        return Map.of("ok", true, "id", id);
    }

    @GetMapping("/calendar/connections")
    List<Map<String, Object>> listConnections(@AuthenticationPrincipal Jwt jwt) {
        int user = Integer.parseInt(jwt.getSubject());
        return tenant.in(company(jwt), db -> db.queryForList(
            "SELECT id, provider, server_url, calendar_path, username, timezone, last_synced_at, active FROM calendar_connections WHERE user_id=? ORDER BY id DESC", user));
    }

    /** D2 : Déclenche une synchronisation CalDAV (PULL + détection de conflits). */
    @PostMapping("/calendar/sync")
    Map<String, Object> syncCalendar(@RequestBody(required = false) Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        int company = company(jwt);
        int user = Integer.parseInt(jwt.getSubject());
        if (body != null && body.containsKey("ics") && !body.get("ics").isBlank()) {
            var events = Calendar.parse(body.get("ics"));
            var res = calDav.syncConnection(company, user, events);
            return Map.of("imported", res.imported(), "updated", res.updated(), "conflicts", res.conflicts());
        }
        var conns = tenant.in(company, db -> db.queryForList(
            "SELECT server_url, username, secret_encrypted FROM calendar_connections WHERE user_id=? AND active ORDER BY id DESC LIMIT 1", user));
        if (conns.isEmpty()) throw error(HttpStatus.NOT_FOUND, "Aucune connexion CalDAV configurée");
        var c = conns.get(0);
        try {
            var events = calDav.fetchEvents((String) c.get("server_url"), (String) c.get("username"), (String) c.get("secret_encrypted"));
            var res = calDav.syncConnection(company, user, events);
            return Map.of("imported", res.imported(), "updated", res.updated(), "conflicts", res.conflicts());
        } catch (Exception e) {
            throw error(HttpStatus.BAD_GATEWAY, "Échec de synchronisation CalDAV : " + e.getMessage());
        }
    }

    /** Entretiens confirmés de l'utilisateur, au format iCalendar avec durée réelle et fuseau horaire. */
    @GetMapping("/calendar")
    Map<String, String> exportCalendar(@AuthenticationPrincipal Jwt jwt) {
        var format = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(java.time.ZoneOffset.UTC);
        var rows = tenant.in(company(jwt), db -> db.queryForList("""
            SELECT s.id, s.starts_at, s.ends_at, i.video_url, i.timezone
            FROM slots s
            JOIN interviews i ON i.id=s.interview_id
            JOIN participants p ON p.interview_id=s.interview_id
            WHERE s.chosen AND p.user_id=? ORDER BY s.starts_at
            """, Integer.parseInt(jwt.getSubject())));
        var ics = new StringBuilder("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//TalentHub//FR\r\n");
        for (var row : rows) {
            ics.append("BEGIN:VEVENT\r\nUID:slot-").append(row.get("id")).append("@talenthub")
               .append("\r\nDTSTAMP:").append(format.format(Instant.now()))
               .append("\r\nDTSTART:").append(format.format(((java.sql.Timestamp) row.get("starts_at")).toInstant()))
               .append("\r\nDTEND:").append(format.format(((java.sql.Timestamp) row.get("ends_at")).toInstant()))
               .append("\r\nSUMMARY:Entretien TalentHub");
            if (row.get("video_url") != null && !String.valueOf(row.get("video_url")).isBlank()) {
                ics.append("\r\nLOCATION:").append(row.get("video_url"));
            }
            ics.append("\r\nEND:VEVENT\r\n");
        }
        return Map.of("ics", ics.append("END:VCALENDAR\r\n").toString());
    }

    @PostMapping("/applications/{id}/interviews")
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Object> plan(@PathVariable int id, @RequestBody Plan plan, @AuthenticationPrincipal Jwt jwt) {
        if (plan.starts() == null || plan.starts().isEmpty() || plan.starts().size() > 3)
            throw error(HttpStatus.BAD_REQUEST, "Proposez un à trois créneaux");
        List<OffsetDateTime> starts;
        try { starts = plan.starts().stream().map(OffsetDateTime::parse).distinct().toList(); }
        catch (DateTimeParseException e) { throw error(HttpStatus.BAD_REQUEST, "Date invalide"); }
        String tz = (plan.timezone() == null || plan.timezone().isBlank()) ? "Africa/Casablanca" : plan.timezone();
        try { ZoneId.of(tz); } catch (Exception e) { throw error(HttpStatus.BAD_REQUEST, "Fuseau horaire invalide"); }

        String video = Objects.requireNonNullElse(plan.video_url(), "");
        String provider = "externe";
        if (video.isEmpty() && Boolean.TRUE.equals(plan.auto_video())) {
            video = jitsiBase + "/talenthub-" + UUID.randomUUID().toString().substring(0, 12);
            provider = "jitsi";
        }
        if (!starts.stream().allMatch(d -> d.isAfter(OffsetDateTime.now())) || plan.minutes() < 15 || plan.minutes() > 480 || plan.participants() == null || plan.participants().isEmpty() || (!video.isEmpty() && !video.startsWith("https://")))
            throw error(HttpStatus.BAD_REQUEST, "Date future, durée, participants ou lien invalides");
        String finalVideo = video;
        String finalProvider = provider;
        return tenant.in(company(jwt), db -> {
            if (db.queryForObject("SELECT count(*) FROM applications WHERE id=?", Integer.class, id) == 0)
                throw error(HttpStatus.NOT_FOUND, "Candidature introuvable");
            Integer interview = db.queryForObject(
                "INSERT INTO interviews(company_id,application_id,video_url,timezone,provider,external_event_uid) VALUES (?,?,?,?,?,?) RETURNING id",
                Integer.class, company(jwt), id, finalVideo, tz, finalProvider, "int-" + UUID.randomUUID());
            for (Integer user : plan.participants()) db.update("INSERT INTO participants(company_id,interview_id,user_id) VALUES (?,?,?)", company(jwt), interview, user);
            for (var start : starts) {
                var end = start.plusMinutes(plan.minutes());
                if (!Calendar.allFree(db, interview, start, end)) throw error(HttpStatus.CONFLICT, "Un intervenant est occupé sur l’un des créneaux");
                db.update("INSERT INTO slots(company_id,interview_id,starts_at,ends_at) VALUES (?,?,?,?)", company(jwt), interview, start, end);
            }
            var claims = JwtClaimsSet.builder().id(UUID.randomUUID().toString()).subject(String.valueOf(interview))
                .claim("company", company(jwt)).claim("use", "candidate").expiresAt(Instant.now().plusSeconds(604800)).build();
            return Map.of("token", encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue(),
                "video_url", finalVideo, "timezone", tz);
        });
    }

    @PostMapping("/interviews/view")
    Map<String, Object> view(@RequestBody Link link) { return slot(link, false); }

    @PostMapping("/interviews/confirm")
    Map<String, Object> confirm(@RequestBody Link link) { return slot(link, true); }

    private Map<String, Object> slot(Link link, boolean confirm) {
        Jwt jwt;
        try { jwt = decoder.decode(link.token()); }
        catch (JwtException | IllegalArgumentException e) { throw error(HttpStatus.UNAUTHORIZED, "Lien invalide ou expiré"); }
        if (!"candidate".equals(jwt.getClaimAsString("use"))) throw error(HttpStatus.UNAUTHORIZED, "Lien invalide");
        int interview = Integer.parseInt(jwt.getSubject());
        return tenant.in(company(jwt), db -> {
            var meeting = db.queryForList("SELECT video_url, timezone FROM interviews WHERE id=? FOR UPDATE", interview);
            if (meeting.isEmpty()) throw error(HttpStatus.NOT_FOUND, "Entretien introuvable");
            var slots = db.queryForList("SELECT id, starts_at, ends_at, chosen FROM slots WHERE interview_id=? ORDER BY starts_at", interview);
            if (confirm && slots.stream().noneMatch(row -> (Boolean) row.get("chosen"))) {
                var row = slots.stream().filter(r -> r.get("id").equals(link.slot_id())).findFirst()
                    .orElseThrow(() -> error(HttpStatus.BAD_REQUEST, "Créneau inconnu"));
                var start = (java.sql.Timestamp) row.get("starts_at");
                if (start.toInstant().isBefore(Instant.now()) || !Calendar.allFree(db, interview, start, row.get("ends_at")))
                    throw error(HttpStatus.CONFLICT, "Ce créneau n’est plus disponible, choisissez-en un autre");
                db.update("UPDATE slots SET chosen=true WHERE id=?", row.get("id"));
                db.update("UPDATE interviews SET status='confirmé' WHERE id=?", interview);
                row.put("chosen", true);
            }
            return Map.of("slots", slots, "video_url", String.valueOf(meeting.get(0).get("video_url")), "timezone", String.valueOf(meeting.get(0).get("timezone")));
        });
    }

    private static int company(Jwt jwt) { return ((Number) jwt.getClaim("company")).intValue(); }
    private static ResponseStatusException error(HttpStatus status, String message) { return new ResponseStatusException(status, message); }
}
