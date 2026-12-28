package com.talenthub.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.talenthub.service.TenantDb;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Questions de présélection d'une offre. */
@RestController
@RequestMapping("/api/v1/offers/{id}/questions")
public class QuestionController {
    private final JdbcTemplate jdbc;
    private final TenantDb tenant;
    private final ObjectMapper json;

    public QuestionController(JdbcTemplate jdbc, TenantDb tenant, ObjectMapper json) {
        this.jdbc = jdbc;
        this.tenant = tenant;
        this.json = json;
    }

    @GetMapping
    List<String> list(@PathVariable int id) {
        return jdbc.queryForList("SELECT q.value FROM offers o, jsonb_array_elements_text(o.questions) WITH ORDINALITY AS q(value, n) WHERE o.id=? AND o.status='publiée' ORDER BY q.n", String.class, id);
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('recruteur','admin')")
    Map<String, Boolean> save(@PathVariable int id, @RequestBody Map<String, List<String>> body, @AuthenticationPrincipal Jwt jwt) throws JsonProcessingException {
        var questions = body.getOrDefault("questions", List.of());
        if (questions.size() > 10 || questions.stream().anyMatch(q -> q.isBlank() || q.length() > 300) || questions.stream().distinct().count() != questions.size())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dix questions différentes au maximum");
        String value = json.writeValueAsString(questions);
        int changed = tenant.in(((Number) jwt.getClaim("company")).intValue(), db -> db.update("UPDATE offers SET questions=?::jsonb WHERE id=?", value, id));
        if (changed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Offre introuvable");
        return Map.of("ok", true);
    }
}
