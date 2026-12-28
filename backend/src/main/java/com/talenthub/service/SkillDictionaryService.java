package com.talenthub.service;

import java.util.*;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Référentiel de compétences et synonymes en base de données (C2).
 * Utilisé par CvReader et Matching avec repli gracieux sur le dictionnaire embarqué.
 */
@Service
public class SkillDictionaryService {
    private final JdbcTemplate jdbc;
    private volatile Map<String, String> cachedSynonyms;

    public SkillDictionaryService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, String> getSynonyms() {
        Map<String, String> local = cachedSynonyms;
        if (local != null) return local;
        return reload();
    }

    public Map<String, String> reload() {
        Map<String, String> map = new LinkedHashMap<>();
        try {
            var rows = jdbc.queryForList("SELECT canonical, array_to_string(synonyms, ',') AS syns FROM skills_dictionary");
            for (var row : rows) {
                String canonical = String.valueOf(row.get("canonical")).trim().toLowerCase(Locale.ROOT);
                map.put(canonical, canonical);
                Object syns = row.get("syns");
                if (syns != null && !String.valueOf(syns).isBlank()) {
                    for (String s : String.valueOf(syns).split(",")) {
                        String clean = s.trim().toLowerCase(Locale.ROOT);
                        if (!clean.isEmpty()) map.put(clean, canonical);
                    }
                }
            }
            cachedSynonyms = Collections.unmodifiableMap(map);
        } catch (Exception e) {
            LoggerFactory.getLogger(SkillDictionaryService.class).debug("Fallback dictionary: {}", e.getMessage());
            return Map.of();
        }
        return cachedSynonyms;
    }

    public List<Map<String, Object>> listSkills() {
        return jdbc.queryForList("SELECT id, canonical, category, array_to_string(synonyms, ', ') AS synonyms FROM skills_dictionary ORDER BY canonical");
    }

    public List<Map<String, Object>> listJobTitles() {
        return jdbc.queryForList("SELECT id, canonical, array_to_string(synonyms, ', ') AS synonyms FROM job_titles_dictionary ORDER BY canonical");
    }

    public void upsertSkill(String canonical, String category, List<String> synonyms) {
        String norm = canonical.trim().toLowerCase(Locale.ROOT);
        String[] arr = synonyms.stream().map(s -> s.trim().toLowerCase(Locale.ROOT)).filter(s -> !s.isEmpty()).distinct().toArray(String[]::new);
        jdbc.update(
            "INSERT INTO skills_dictionary (canonical, category, synonyms) VALUES (?,?,?) ON CONFLICT (canonical) DO UPDATE SET category=EXCLUDED.category, synonyms=EXCLUDED.synonyms",
            norm, category == null || category.isBlank() ? "technique" : category.trim(), arr);
        cachedSynonyms = null;
    }
}
