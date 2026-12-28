package com.talenthub.service;

import java.util.*;

/**
 * Score explicable sur 100. Aucun critère sensible et aucune élimination automatique.
 * - v1 (compatibilité ascendante) : compétences 70, expérience 20, localisation 10.
 * - v2 (cahier des charges C3) : compétences 60, expérience 20, localisation 10, rémunération 10.
 */
public final class Matching {
    public record Criterion(String label, int weight, boolean eliminatory) {}
    public record Line(String label, long max, long points) {}
    public record Result(long total, List<Line> detail, List<String> missing, List<String> knockout, String modelVersion) {
        /** Constructeur de compatibilité. */
        public Result(long total, List<Line> detail, List<String> missing, List<String> knockout) {
            this(total, detail, missing, knockout, "v2");
        }
    }

    private static final Map<String, String> SYNONYMS = new LinkedHashMap<>(Map.ofEntries(
        Map.entry("js", "javascript"), Map.entry("ecmascript", "javascript"), Map.entry("es6", "javascript"),
        Map.entry("ts", "typescript"),
        Map.entry("reactjs", "react"), Map.entry("react.js", "react"),
        Map.entry("vuejs", "vue"), Map.entry("vue.js", "vue"),
        Map.entry("angularjs", "angular"),
        Map.entry("nodejs", "node"), Map.entry("node.js", "node"),
        Map.entry("springboot", "spring"), Map.entry("spring boot", "spring"), Map.entry("spring-boot", "spring"),
        Map.entry("postgres", "postgresql"), Map.entry("psql", "postgresql"),
        Map.entry("mariadb", "mysql"),
        Map.entry("mongo", "mongodb"),
        Map.entry("k8s", "kubernetes"),
        Map.entry("valkey", "redis"),
        Map.entry("cicd", "ci/cd"), Map.entry("github actions", "ci/cd"), Map.entry("jenkins", "ci/cd"),
        Map.entry("scrum", "agile"), Map.entry("kanban", "agile"),
        Map.entry("py", "python"), Map.entry("j2ee", "java"), Map.entry("jdk", "java"),
        Map.entry("ui/ux", "figma"), Map.entry("ux", "figma"),
        Map.entry("api rest", "rest"), Map.entry("restful", "rest"),
        Map.entry("amazon web services", "aws"), Map.entry("github", "git"), Map.entry("gitlab", "git")
    ));

    private static final Map<String, String> JOB_TITLE_SYNONYMS = Map.ofEntries(
        Map.entry("full stack", "développeur full-stack"),
        Map.entry("fullstack", "développeur full-stack"),
        Map.entry("développeur fullstack", "développeur full-stack"),
        Map.entry("back-end", "développeur backend"),
        Map.entry("développeur java", "développeur backend"),
        Map.entry("front-end", "développeur frontend"),
        Map.entry("développeur react", "développeur frontend"),
        Map.entry("sre", "devops engineer"),
        Map.entry("cloud engineer", "devops engineer"),
        Map.entry("product owner", "chef de projet"),
        Map.entry("scrum master", "chef de projet")
    );

    private Matching() {}

    public static String normalize(String value) {
        return normalize(value, SYNONYMS);
    }

    public static String normalize(String value, Map<String, String> customSynonyms) {
        if (value == null) return "";
        String v = value.trim().toLowerCase(Locale.ROOT);
        if (customSynonyms != null && customSynonyms.containsKey(v)) return customSynonyms.get(v);
        return SYNONYMS.getOrDefault(v, v);
    }

    public static String normalizeJobTitle(String title) {
        if (title == null) return "";
        String t = title.trim().toLowerCase(Locale.ROOT);
        return JOB_TITLE_SYNONYMS.getOrDefault(t, t);
    }

    /** v1 conservée pour compatibilité avec les tests existants : compétences 70, expérience 20, localisation 10. */
    public static Result match(List<Criterion> criteria, int minYears, String location, String skills, double years, String city) {
        return compute(criteria, minYears, location, null, null, skills, years, city, null, false, SYNONYMS);
    }

    /** v2 complète (C3) : compétences 60, expérience 20, localisation 10, rémunération 10. */
    public static Result matchV2(
            List<Criterion> criteria,
            int minYears,
            String location,
            Integer salaryMin,
            Integer salaryMax,
            String skills,
            double years,
            String city,
            Integer expectedSalary) {
        return compute(criteria, minYears, location, salaryMin, salaryMax, skills, years, city, expectedSalary, true, SYNONYMS);
    }

    public static Result matchV2(
            List<Criterion> criteria,
            int minYears,
            String location,
            Integer salaryMin,
            Integer salaryMax,
            String skills,
            double years,
            String city,
            Integer expectedSalary,
            Map<String, String> customSynonyms) {
        return compute(criteria, minYears, location, salaryMin, salaryMax, skills, years, city, expectedSalary, true, customSynonyms);
    }

    private static Result compute(
            List<Criterion> criteria,
            int minYears,
            String location,
            Integer salaryMin,
            Integer salaryMax,
            String skills,
            double years,
            String city,
            Integer expectedSalary,
            boolean includeSalary,
            Map<String, String> synonyms) {
        double skillWeight = includeSalary ? 60.0 : 70.0;
        var have = new HashSet<String>();
        if (skills != null) {
            for (String s : skills.split("[,;\\n]")) {
                String n = normalize(s, synonyms);
                if (!n.isEmpty()) have.add(n);
            }
        }
        int sum = criteria.stream().mapToInt(Criterion::weight).sum();
        var detail = new ArrayList<Line>();
        var missing = new ArrayList<String>();
        var knockout = new ArrayList<String>();
        double total = 0;
        for (Criterion c : criteria) {
            boolean found = have.contains(normalize(c.label(), synonyms));
            double max = sum == 0 ? 0 : skillWeight * c.weight() / sum;
            total += found ? max : 0;
            detail.add(new Line(c.label(), Math.round(max), found ? Math.round(max) : 0));
            if (!found) missing.add(c.label());
            if (!found && c.eliminatory()) knockout.add(c.label());
        }
        if (criteria.isEmpty()) total += skillWeight;

        double experience = minYears <= 0 ? 20 : 20 * Math.min(Math.max(years, 0) / minYears, 1);
        double place = location == null || location.isBlank()
            || location.toLowerCase(Locale.ROOT).contains("remote")
            || location.toLowerCase(Locale.ROOT).contains("télétravail")
            || (city != null && normalize(location, synonyms).equals(normalize(city, synonyms)))
            ? 10 : 0;

        detail.add(new Line("Expérience", 20, Math.round(experience)));
        detail.add(new Line("Localisation", 10, Math.round(place)));

        double salaryPoints = 0;
        if (includeSalary) {
            salaryPoints = scoreSalary(salaryMin, salaryMax, expectedSalary);
            detail.add(new Line("Rémunération", 10, Math.round(salaryPoints)));
        }

        long finalScore = Math.min(100, Math.max(0, Math.round(total + experience + place + salaryPoints)));
        return new Result(finalScore, detail, missing, knockout, includeSalary ? "v2" : "v1");
    }

    /**
     * Barème rémunération (0 à 10) :
     * - Non renseigné par le candidat ou pas de budget défini : neutre (10 si non bloquant? non : 7 neutre pour ne pas pénaliser à tort ni favoriser).
     * - Dans la fourchette [salaryMin, salaryMax] ou inférieur/égal à salaryMax : 10 points.
     * - Jusqu'à +10 % au-dessus de salaryMax : 6 points.
     * - Jusqu'à +25 % au-dessus de salaryMax : 3 points.
     * - Plus de +25 % au-dessus de salaryMax : 0 point.
     */
    public static double scoreSalary(Integer salaryMin, Integer salaryMax, Integer expectedSalary) {
        if (expectedSalary == null || expectedSalary <= 0) return 7;
        if (salaryMax == null || salaryMax <= 0) return 7;
        if (expectedSalary <= salaryMax) return 10;
        double ratio = (double) (expectedSalary - salaryMax) / salaryMax;
        if (ratio <= 0.10) return 6;
        if (ratio <= 0.25) return 3;
        return 0;
    }
}
