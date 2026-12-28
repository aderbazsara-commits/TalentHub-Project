package com.talenthub.web;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/offers")
public class OfferController {
    private final JdbcTemplate jdbc;

    public OfferController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping
    List<Map<String, Object>> published() {
        return jdbc.queryForList("""
            SELECT o.id, o.title, o.description, o.location, o.contract, o.closes_on,
                   o.min_years, o.salary_min, o.salary_max, o.currency, o.remote_policy, o.department,
                   o.created_at, c.name AS company_name, c.career_slug
            FROM offers o
            JOIN companies c ON c.id = o.company_id
            WHERE o.status = 'publiée' AND (o.closes_on IS NULL OR o.closes_on >= current_date)
            ORDER BY o.id DESC
            """);
    }
}
