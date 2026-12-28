package com.talenthub.service;

import static org.junit.jupiter.api.Assertions.*;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class CalendarTest {
    @Test
    void litLesEvenementsUtc() {
        var events = Calendar.parse("BEGIN:VEVENT\nUID:ev-1\nSEQUENCE:2\nDTSTART:20270104T090000Z\nDTEND:20270104T100000Z\nEND:VEVENT");
        assertEquals(1, events.size());
        assertEquals(9, events.get(0).start().getHour());
        assertEquals("ev-1", events.get(0).uid());
        assertEquals(2, events.get(0).sequence());
    }

    @Test
    void gereFuseauHoraireNomme() {
        String ics = "BEGIN:VEVENT\nDTSTART;TZID=Europe/Paris:20270704T100000\nDTEND;TZID=Europe/Paris:20270704T113000\nEND:VEVENT";
        var events = Calendar.parse(ics);
        assertEquals(1, events.size());
        // En été Europe/Paris = UTC+2 → 10:00 Paris = 08:00 UTC
        assertEquals(8, events.get(0).start().withOffsetSameInstant(ZoneOffset.UTC).getHour());
        assertEquals(90, java.time.Duration.between(events.get(0).start(), events.get(0).end()).toMinutes());
    }

    @Test
    void deploieLesRecurrencesHebdomadaires() {
        String ics = "BEGIN:VEVENT\nUID:standup\nDTSTART:20270104T090000Z\nDTEND:20270104T093000Z\nRRULE:FREQ=WEEKLY;COUNT=4\nEND:VEVENT";
        var events = Calendar.parse(ics);
        assertEquals(4, events.size());
        assertEquals(4, events.get(0).start().getDayOfMonth());
        assertEquals(25, events.get(3).start().getDayOfMonth());
    }

    @Test
    void genereUnIcsValideAvecFuseau() {
        String ics = Calendar.toIcsEvent(
            "slot-42",
            OffsetDateTime.of(2027, 2, 10, 14, 0, 0, 0, ZoneOffset.UTC),
            OffsetDateTime.of(2027, 2, 10, 15, 0, 0, 0, ZoneOffset.UTC),
            "Entretien technique",
            "https://meet.jit.si/talenthub-abc",
            "Africa/Casablanca");
        assertTrue(ics.contains("BEGIN:VCALENDAR"));
        assertTrue(ics.contains("UID:slot-42@talenthub"));
        assertTrue(ics.contains("X-WR-TIMEZONE:Africa/Casablanca"));
    }
}
