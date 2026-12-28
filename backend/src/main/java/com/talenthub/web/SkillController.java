package com.talenthub.web;

import com.talenthub.service.SkillDictionaryService;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** C2 : API du référentiel de compétences, synonymes et intitulés de poste. */
@RestController
@RequestMapping("/api/v1/skills")
public class SkillController {
    record SkillPayload(String canonical, String category, List<String> synonyms) {}

    private final SkillDictionaryService dict;

    public SkillController(SkillDictionaryService dict) {
        this.dict = dict;
    }

    @GetMapping
    List<Map<String, Object>> skills() {
        return dict.listSkills();
    }

    @GetMapping("/job-titles")
    List<Map<String, Object>> jobTitles() {
        return dict.listJobTitles();
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('admin','superadmin')")
    Map<String, Boolean> upsert(@RequestBody SkillPayload body) {
        if (body.canonical() == null || body.canonical().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nom canonique obligatoire");
        }
        dict.upsertSkill(body.canonical(), body.category(), body.synonyms() == null ? List.of() : body.synonyms());
        return Map.of("ok", true);
    }
}
