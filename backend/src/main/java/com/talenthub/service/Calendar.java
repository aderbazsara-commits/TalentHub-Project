package com.talenthub.service;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Analyse et export iCalendar (RFC 5545) :
 * - Dates UTC (...Z) et dates avec fuseau nommé (TZID=Africa/Casablanca, Europe/Paris, etc.)
 * - Récurrences RRULE (DAILY, WEEKLY, MONTHLY) avec COUNT ou UNTIL (borné à 100 occurrences)
 * - UID et SEQUENCE pour la détection de modifications / synchronisation bidirectionnelle
 */
public final class Calendar {
    public record Event(OffsetDateTime start, OffsetDateTime end, String uid, int sequence) {
        public Event(OffsetDateTime start, OffsetDateTime end) {
            this(start, end, null, 0);
        }
    }

    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmssX");
    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
    private static final Pattern EVENT = Pattern.compile("BEGIN:VEVENT(.*?)END:VEVENT", Pattern.DOTALL);
    private static final Pattern PROP_LINE = Pattern.compile("^([A-Z-]+)(?:;([^:]+))?:(.*)$", Pattern.MULTILINE);
    private static final int MAX_RECURRENCES = 100;

    private Calendar() {}

    public static List<Event> parse(String ics) {
        if (ics == null || ics.isBlank()) return List.of();
        String unfolded = ics.replaceAll("\\r?\\n[ \\t]", "");
        var results = new ArrayList<Event>();
        var matcher = EVENT.matcher(unfolded);
        while (matcher.find()) {
            String block = matcher.group(1);
            OffsetDateTime start = parseDateTime(block, "DTSTART");
            OffsetDateTime end = parseDateTime(block, "DTEND");
            if (start == null || end == null || !end.isAfter(start)) continue;
            String uid = propValue(block, "UID");
            String seqStr = propValue(block, "SEQUENCE");
            int seq = 0;
            if (seqStr != null && seqStr.matches("\\d+")) seq = Integer.parseInt(seqStr);
            String rrule = propValue(block, "RRULE");
            if (rrule == null || rrule.isBlank()) {
                results.add(new Event(start, end, uid, seq));
            } else {
                results.addAll(expandRecurrence(start, end, uid, seq, rrule));
            }
        }
        return results;
    }

    private static List<Event> expandRecurrence(OffsetDateTime start, OffsetDateTime end, String uid, int seq, String rrule) {
        var params = new HashMap<String, String>();
        for (String part : rrule.split(";")) {
            int eq = part.indexOf('=');
            if (eq > 0) params.put(part.substring(0, eq).trim().toUpperCase(Locale.ROOT), part.substring(eq + 1).trim());
        }
        String freq = params.getOrDefault("FREQ", "");
        int interval = params.containsKey("INTERVAL") && params.get("INTERVAL").matches("\\d+")
            ? Math.max(1, Integer.parseInt(params.get("INTERVAL"))) : 1;
        int maxCount = params.containsKey("COUNT") && params.get("COUNT").matches("\\d+")
            ? Math.min(MAX_RECURRENCES, Integer.parseInt(params.get("COUNT"))) : 12;
        OffsetDateTime until = null;
        if (params.containsKey("UNTIL")) {
            String rawUntil = params.get("UNTIL");
            try {
                until = rawUntil.endsWith("Z")
                    ? OffsetDateTime.parse(rawUntil, UTC)
                    : LocalDateTime.parse(rawUntil, LOCAL).atOffset(start.getOffset());
            } catch (Exception ignored) {}
        }

        Duration duration = Duration.between(start, end);
        var out = new ArrayList<Event>();
        OffsetDateTime cursor = start;
        for (int i = 0; i < maxCount; i++) {
            if (until != null && cursor.isAfter(until)) break;
            out.add(new Event(cursor, cursor.plus(duration), uid != null ? uid + "#" + i : null, seq));
            cursor = switch (freq) {
                case "DAILY" -> cursor.plusDays(interval);
                case "WEEKLY" -> cursor.plusWeeks(interval);
                case "MONTHLY" -> cursor.plusMonths(interval);
                default -> null;
            };
            if (cursor == null) break;
        }
        return out;
    }

    private static OffsetDateTime parseDateTime(String block, String key) {
        var m = PROP_LINE.matcher(block);
        while (m.find()) {
            if (!m.group(1).equalsIgnoreCase(key)) continue;
            String params = m.group(2);
            String val = m.group(3).trim();
            try {
                if (val.endsWith("Z")) return OffsetDateTime.parse(val, UTC);
                if (params != null && params.toUpperCase(Locale.ROOT).contains("TZID=")) {
                    String tz = null;
                    for (String p : params.split(";")) {
                        if (p.toUpperCase(Locale.ROOT).startsWith("TZID=")) tz = p.substring(5).trim();
                    }
                    if (tz != null) {
                        ZoneId zone = ZoneId.of(tz);
                        return LocalDateTime.parse(val, LOCAL).atZone(zone).toOffsetDateTime();
                    }
                }
                if (val.length() == 15) return LocalDateTime.parse(val, LOCAL).atOffset(ZoneOffset.UTC);
                return OffsetDateTime.parse(val);
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private static String propValue(String block, String key) {
        var m = PROP_LINE.matcher(block);
        while (m.find()) {
            if (m.group(1).equalsIgnoreCase(key)) return m.group(3).trim();
        }
        return null;
    }

    public static String toIcsEvent(String uid, OffsetDateTime start, OffsetDateTime end, String summary, String description, String timezone) {
        ZoneId zone = ZoneId.of(timezone == null || timezone.isBlank() ? "UTC" : timezone);
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
        var sb = new StringBuilder();
        sb.append("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//TalentHub//FR\r\n");
        sb.append("X-WR-TIMEZONE:").append(zone.getId()).append("\r\n");
        sb.append("BEGIN:VEVENT\r\nUID:").append(uid).append("@talenthub\r\n");
        sb.append("DTSTAMP:").append(fmt.format(Instant.now())).append("\r\n");
        sb.append("DTSTART:").append(fmt.format(start.toInstant())).append("\r\n");
        sb.append("DTEND:").append(fmt.format(end.toInstant())).append("\r\n");
        sb.append("SUMMARY:").append(summary == null ? "Entretien TalentHub" : summary.replace("\n", " ")).append("\r\n");
        if (description != null && !description.isBlank()) {
            sb.append("DESCRIPTION:").append(description.replace("\n", "\\n")).append("\r\n");
        }
        sb.append("END:VEVENT\r\nEND:VCALENDAR\r\n");
        return sb.toString();
    }

    /** Vrai si aucun intervenant obligatoire n'est occupé. Verrouille les intervenants jusqu'à la fin de la transaction. */
    public static boolean allFree(JdbcTemplate db, int interview, Object start, Object end) {
        db.queryForList("SELECT u.id FROM users u JOIN participants p ON p.user_id=u.id WHERE p.interview_id=? AND p.mandatory ORDER BY u.id FOR UPDATE OF u", interview);
        return db.queryForObject("""
            SELECT count(*) FROM (
              SELECT 1 FROM busy b JOIN participants p ON p.user_id=b.user_id
               WHERE p.interview_id=? AND p.mandatory AND b.starts_at<? AND b.ends_at>?
              UNION ALL
              SELECT 1 FROM slots s JOIN participants o ON o.interview_id=s.interview_id JOIN participants p ON p.user_id=o.user_id
               WHERE p.interview_id=? AND p.mandatory AND s.chosen AND s.starts_at<? AND s.ends_at>?) clash
            """, Integer.class, interview, end, start, interview, end, start) == 0;
    }
}
