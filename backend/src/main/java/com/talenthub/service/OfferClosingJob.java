package com.talenthub.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Clôture automatique des offres dont la date est passée. */
@Component
public class OfferClosingJob {
    private final JdbcTemplate db;

    public OfferClosingJob(JdbcTemplate db) { this.db = db; }

    @Scheduled(initialDelay = 20_000, fixedDelay = 3_600_000)
    public void run() {
        db.update("UPDATE offers SET status='close' WHERE status='publiée' AND closes_on < current_date");
    }
}
