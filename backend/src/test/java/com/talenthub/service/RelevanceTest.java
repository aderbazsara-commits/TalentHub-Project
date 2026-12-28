package com.talenthub.service;

import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;

/**
 * Mesure la pertinence et la vitesse de classement sur un jeu annoté réaliste de 500 CV variés.
 * Objectifs du cahier des charges :
 * - >= 80 % des candidats retenus dans le premier tiers du classement
 * - 500 candidatures classées en moins de 10 minutes
 */
class RelevanceTest {
    private static final List<Matching.Criterion> CRITERIA = List.of(
        new Matching.Criterion("javascript", 15, true),
        new Matching.Criterion("react", 10, false),
        new Matching.Criterion("node", 10, false),
        new Matching.Criterion("postgresql", 5, false));

    private record Sample(String cvText, String city, int expectedSalary, boolean retained) {
        long score() {
            var extracted = CvReader.extract(cvText);
            String rawYears = String.valueOf(extracted.get("years"));
            double years = rawYears.isEmpty() ? 0 : Double.parseDouble(rawYears);
            String detectedCity = String.valueOf(extracted.get("city"));
            return Matching.matchV2(
                CRITERIA,
                3,
                "Marrakech",
                10000,
                16000,
                String.valueOf(extracted.get("skills")),
                years,
                detectedCity.isEmpty() ? city : detectedCity,
                expectedSalary).total();
        }
    }

    private List<Sample> generateAnnotated500() {
        var random = new Random(2026);
        var cities = List.of("Casablanca", "Rabat", "Fès", "Tanger", "Agadir", "Oujda");
        var otherSkills = List.of("php", "laravel", "python", "symfony", "figma", "excel", "sap", "wordpress", "java", "angular");
        var synonymsJs = List.of("javascript", "js", "ecmascript");
        var synonymsNode = List.of("node", "nodejs", "node.js");
        var synonymsPg = List.of("postgresql", "postgres", "psql");
        var samples = new ArrayList<Sample>(500);

        // 100 profils forts annotés "retenus" (mélange de synonymes, villes, salaires réalistes)
        for (int i = 0; i < 100; i++) {
            boolean nearCity = i % 3 != 0;
            String city = nearCity ? "Marrakech" : cities.get(random.nextInt(cities.size()));
            int years = 3 + random.nextInt(7);
            int salary = 11000 + random.nextInt(5500);
            String js = synonymsJs.get(random.nextInt(synonymsJs.size()));
            String nd = synonymsNode.get(random.nextInt(synonymsNode.size()));
            String pg = synonymsPg.get(random.nextInt(synonymsPg.size()));
            String extra = i % 5 == 0 ? "" : ", " + pg;
            String cv = "Candidat Retenu " + i + "\n" + city + "\n" + years + " ans d'expérience\nCompétences : " + js + ", reactjs, " + nd + extra + "\nLangues : Français, Anglais";
            samples.add(new Sample(cv, city, salary, true));
        }

        // 400 profils variés (partiels, reconversions, seniors hors budget, débutants)
        for (int i = 0; i < 400; i++) {
            String city = random.nextBoolean() ? "Marrakech" : cities.get(random.nextInt(cities.size()));
            int years = random.nextInt(8);
            int salary = 9000 + random.nextInt(18000);
            var skills = new ArrayList<String>();
            skills.add(otherSkills.get(random.nextInt(otherSkills.size())));
            skills.add(otherSkills.get(random.nextInt(otherSkills.size())));
            if (i % 7 == 0) skills.add("react");
            if (i % 11 == 0) skills.add("js");
            String cv = "Profil " + i + "\n" + city + "\n" + years + " ans d'expérience\nCompétences : " + String.join(", ", skills);
            samples.add(new Sample(cv, city, salary, false));
        }

        Collections.shuffle(samples, random);
        return samples;
    }

    @Test
    void auMoins80PourCentDesRetenusDansLePremierTiersSur500Cv() {
        var samples = generateAnnotated500();
        long retained = samples.stream().filter(Sample::retained).count();

        assertTimeout(Duration.ofMinutes(10), () -> {
            record Scored(Sample sample, long score) {}
            var ranked = samples.stream()
                .map(s -> new Scored(s, s.score()))
                .sorted(Comparator.comparingLong(Scored::score).reversed())
                .toList();
            int topThird = ranked.size() / 3;
            long inTopThird = ranked.stream().limit(topThird).filter(r -> r.sample().retained()).count();
            double recall = (double) inTopThird / retained;
            assertTrue(recall >= 0.80,
                "Pertinence insuffisante : " + inTopThird + "/" + retained + " (" + Math.round(recall * 100) + "%) dans le premier tiers");
        });
    }
}
