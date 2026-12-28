package com.talenthub.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.stereotype.Service;

/**
 * Client CalDAV standard (RFC 4791) pour synchronisation bidirectionnelle d'agendas externes (D2).
 * - PULL : REPORT calendar-query → détecte ajouts, modifications (UID / SEQUENCE) et conflits avec entretiens confirmés.
 * - PUSH : PUT d'un événement .ics d'entretien vers le calendrier distant.
 */
@Service
public class CalDavService {
    public record SyncResult(int imported, int updated, List<String> conflicts) {}

    @FunctionalInterface
    public interface Transport {
        HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException;
    }

    private final TenantDb tenant;
    private final Transport transport;

    @org.springframework.beans.factory.annotation.Autowired
    public CalDavService(TenantDb tenant) {
        this.tenant = tenant;
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        this.transport = req -> client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    /** Constructeur dédié aux tests unitaires avec transport simulé. */
    CalDavService(TenantDb tenant, Transport transport) {
        this.tenant = tenant;
        this.transport = transport;
    }

    public static String basicAuthHeader(String username, String password) {
        String creds = (username == null ? "" : username) + ":" + (password == null ? "" : password);
        return "Basic " + Base64.getEncoder().encodeToString(creds.getBytes(StandardCharsets.UTF_8));
    }

    public List<Calendar.Event> fetchEvents(String serverUrl, String username, String password) throws IOException, InterruptedException {
        if (serverUrl == null || !(serverUrl.startsWith("https://") || serverUrl.startsWith("http://localhost"))) {
            throw new IllegalArgumentException("URL CalDAV invalide (https requis)");
        }
        String reportBody = """
            <?xml version="1.0" encoding="utf-8" ?>
            <C:calendar-query xmlns:D="DAV:" xmlns:C="urn:ietf:params:xml:ns:caldav">
              <D:prop><D:getetag/><C:calendar-data/></D:prop>
              <C:filter><C:comp-filter name="VCALENDAR"><C:comp-filter name="VEVENT"/></C:comp-filter></C:filter>
            </C:calendar-query>
            """;
        var req = HttpRequest.newBuilder(URI.create(serverUrl))
            .timeout(Duration.ofSeconds(15))
            .header("Content-Type", "application/xml; charset=utf-8")
            .header("Depth", "1")
            .header("Authorization", basicAuthHeader(username, password))
            .method("REPORT", HttpRequest.BodyPublishers.ofString(reportBody, StandardCharsets.UTF_8))
            .build();
        var resp = transport.send(req);
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IOException("CalDAV REPORT HTTP " + resp.statusCode());
        }
        return Calendar.parse(unescapeXml(resp.body()));
    }

    public void pushEvent(String serverUrl, String uid, String username, String password, OffsetDateTime start, OffsetDateTime end, String summary, String description, String timezone) throws IOException, InterruptedException {
        String base = serverUrl.endsWith("/") ? serverUrl : serverUrl + "/";
        String target = base + uid + ".ics";
        String ics = Calendar.toIcsEvent(uid, start, end, summary, description, timezone);
        var req = HttpRequest.newBuilder(URI.create(target))
            .timeout(Duration.ofSeconds(15))
            .header("Content-Type", "text/calendar; charset=utf-8")
            .header("Authorization", basicAuthHeader(username, password))
            .PUT(HttpRequest.BodyPublishers.ofString(ics, StandardCharsets.UTF_8))
            .build();
        var resp = transport.send(req);
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IOException("CalDAV PUT HTTP " + resp.statusCode());
        }
    }

    public SyncResult syncConnection(int companyId, int userId, List<Calendar.Event> incoming) {
        return tenant.in(companyId, db -> {
            int imported = 0;
            int updated = 0;
            List<String> conflicts = new ArrayList<>();
            for (var ev : incoming) {
                if (ev.uid() != null && !ev.uid().isBlank()) {
                    var existing = db.queryForList("SELECT id, sequence_num FROM busy WHERE user_id=? AND external_uid=?", userId, ev.uid());
                    if (!existing.isEmpty()) {
                        int oldSeq = ((Number) existing.get(0).get("sequence_num")).intValue();
                        if (ev.sequence() >= oldSeq) {
                            db.update("UPDATE busy SET starts_at=?, ends_at=?, sequence_num=? WHERE id=?",
                                ev.start(), ev.end(), ev.sequence(), existing.get(0).get("id"));
                            updated++;
                        }
                    } else {
                        db.update("INSERT INTO busy(company_id,user_id,starts_at,ends_at,external_uid,sequence_num,source) VALUES (?,?,?,?,?,?,'caldav')",
                            companyId, userId, ev.start(), ev.end(), ev.uid(), ev.sequence());
                        imported++;
                    }
                } else {
                    db.update("INSERT INTO busy(company_id,user_id,starts_at,ends_at,source) VALUES (?,?,?,?,'caldav')",
                        companyId, userId, ev.start(), ev.end());
                    imported++;
                }
                Integer clash = db.queryForObject("""
                    SELECT count(*) FROM slots s
                    JOIN participants p ON p.interview_id=s.interview_id
                    WHERE p.user_id=? AND p.mandatory AND s.chosen AND s.starts_at<? AND s.ends_at>?
                    """, Integer.class, userId, ev.end(), ev.start());
                if (clash != null && clash > 0) {
                    conflicts.add("Conflit détecté entre " + ev.start() + " et " + ev.end() + (ev.uid() != null ? " (" + ev.uid() + ")" : ""));
                }
            }
            db.update("UPDATE calendar_connections SET last_synced_at=now() WHERE user_id=? AND active", userId);
            return new SyncResult(imported, updated, conflicts);
        });
    }

    static String unescapeXml(String xml) {
        if (xml == null) return "";
        return xml.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").replace("&quot;", "\"");
    }
}
