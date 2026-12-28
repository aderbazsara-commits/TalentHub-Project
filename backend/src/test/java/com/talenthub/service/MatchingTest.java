package com.talenthub.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class MatchingTest {
    @Test
    void signaleLeCritereEliminatoireManquant() {
        var criteria = List.of(new Matching.Criterion("javascript", 10, true), new Matching.Criterion("docker", 10, true));
        var result = Matching.match(criteria, 0, "Rabat", "js", 2, "Rabat");
        assertEquals(65, result.total());
        assertEquals(List.of("docker"), result.knockout());
        assertEquals("v1", result.modelVersion());
    }

    @Test
    void v2IntegreLaRemunerationEtLesSynonymes() {
        var criteria = List.of(
            new Matching.Criterion("javascript", 10, true),
            new Matching.Criterion("spring", 10, false));
        var dansBudget = Matching.matchV2(criteria, 3, "Casablanca", 10000, 15000, "js, springboot", 4, "Casablanca", 14000);
        assertEquals(100, dansBudget.total());
        assertEquals("v2", dansBudget.modelVersion());
        assertTrue(dansBudget.knockout().isEmpty());

        var horsBudget = Matching.matchV2(criteria, 3, "Casablanca", 10000, 15000, "js, springboot", 4, "Casablanca", 25000);
        assertEquals(90, horsBudget.total());
    }

    @Test
    void normaliseLesIntitulesDePoste() {
        assertEquals("développeur full-stack", Matching.normalizeJobTitle("fullstack"));
        assertEquals("devops engineer", Matching.normalizeJobTitle("SRE"));
    }

    @Test
    void accepteTeletravailCommeLocalisationValide() {
        var r = Matching.matchV2(List.of(), 0, "Full Remote", 8000, 12000, "", 2, "Agadir", 11000);
        assertEquals(100, r.total());
    }
}
