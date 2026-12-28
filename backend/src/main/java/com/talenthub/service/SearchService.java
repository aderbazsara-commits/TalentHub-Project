package com.talenthub.service;

import java.util.*;
import org.springframework.stereotype.Service;

/**
 * Recherche plein texte à facettes cloisonnée par entreprise (C5).
 * S'appuie sur l'index GIN tsvector PostgreSQL dans le contexte RLS TenantDb.
 * Interface évolutive vers un moteur dédié (OpenSearch / Meilisearch) indexé par company_id.
 */
@Service
public class SearchService {
    private final TenantDb tenant;

    public SearchService(TenantDb tenant) {
        this.tenant = tenant;
    }

    public Map<String, Object> searchCandidates(
            int companyId,
            String query,
            String city,
            String availability,
            String level,
            String skill,
            int page,
            int size,
            String sort) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        int offset = safePage * safeSize;
        String orderBy = switch (sort == null ? "" : sort) {
            case "name_asc" -> "name ASC";
            case "name_desc" -> "name DESC";
            case "oldest" -> "id ASC";
            default -> "id DESC";
        };

        return tenant.in(companyId, db -> {
            StringBuilder where = new StringBuilder(" WHERE anonymized_at IS NULL");
            List<Object> params = new ArrayList<>();

            if (query != null && !query.isBlank()) {
                where.append(" AND (search_vector @@ plainto_tsquery('simple', ?) OR concat_ws(' ', name, city, array_to_string(skills, ' '), array_to_string(talent_tags, ' ')) ILIKE ?)");
                params.add(query.trim());
                params.add("%" + query.trim() + "%");
            }
            if (city != null && !city.isBlank()) {
                where.append(" AND lower(COALESCE(city,'')) = lower(?)");
                params.add(city.trim());
            }
            if (availability != null && !availability.isBlank()) {
                where.append(" AND lower(COALESCE(availability,'')) = lower(?)");
                params.add(availability.trim());
            }
            if (level != null && !level.isBlank()) {
                where.append(" AND lower(COALESCE(level,'')) = lower(?)");
                params.add(level.trim());
            }
            if (skill != null && !skill.isBlank()) {
                where.append(" AND EXISTS (SELECT 1 FROM unnest(COALESCE(skills, ARRAY[]::text[])) s WHERE lower(s) = lower(?))");
                params.add(skill.trim());
            }

            Integer total = db.queryForObject("SELECT count(*) FROM candidates" + where, Integer.class, params.toArray());

            List<Object> pageParams = new ArrayList<>(params);
            pageParams.add(safeSize);
            pageParams.add(offset);
            var items = db.queryForList(
                "SELECT id, name, email, city, availability, level, expected_salary, array_to_string(skills, ', ') AS skills, array_to_string(talent_tags, ', ') AS tags, created_at FROM candidates"
                    + where + " ORDER BY " + orderBy + " LIMIT ? OFFSET ?",
                pageParams.toArray());

            var facetCities = db.queryForList("SELECT COALESCE(NULLIF(city,''), 'Non renseignée') AS value, count(*) AS count FROM candidates WHERE anonymized_at IS NULL GROUP BY 1 ORDER BY count DESC LIMIT 15");
            var facetAvailability = db.queryForList("SELECT COALESCE(NULLIF(availability,''), 'immediate') AS value, count(*) AS count FROM candidates WHERE anonymized_at IS NULL GROUP BY 1 ORDER BY count DESC");
            var facetLevel = db.queryForList("SELECT COALESCE(NULLIF(level,''), 'confirme') AS value, count(*) AS count FROM candidates WHERE anonymized_at IS NULL GROUP BY 1 ORDER BY count DESC");
            var facetSkills = db.queryForList("SELECT lower(trim(s)) AS value, count(*) AS count FROM candidates, unnest(COALESCE(skills, ARRAY[]::text[])) AS s WHERE anonymized_at IS NULL AND trim(s) <> '' GROUP BY 1 ORDER BY count DESC LIMIT 20");

            return Map.of(
                "items", items,
                "total", total == null ? 0 : total,
                "page", safePage,
                "size", safeSize,
                "facets", Map.of(
                    "cities", facetCities,
                    "availability", facetAvailability,
                    "level", facetLevel,
                    "skills", facetSkills));
        });
    }
}
