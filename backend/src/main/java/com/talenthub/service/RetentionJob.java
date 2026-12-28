package com.talenthub.service;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Anonymise les candidats dont tous les consentements ont expiré. Les statistiques restent. */
@Component
public class RetentionJob {
    private final JdbcTemplate db;

    public RetentionJob(JdbcTemplate db) { this.db = db; }

    @Scheduled(initialDelay = 60_000, fixedDelay = 86_400_000)
    @Transactional
    public void purge() {
        var ids = db.queryForList("SELECT k.id FROM candidates k WHERE k.anonymized_at IS NULL AND NOT EXISTS (SELECT 1 FROM consents c WHERE c.candidate_id=k.id AND c.expires_at > now()) FOR UPDATE", Integer.class);
        for (Integer id : ids) {
            for (String key : db.queryForList("SELECT cv_key FROM candidates WHERE id=? AND cv_key IS NOT NULL", String.class, id)) CvStore.delete(key);
            for (String change : List.of("evaluations SET comment=NULL", "messages SET rendered=NULL, recipient=NULL", "notes SET body=NULL, attachment_key=NULL", "test_attempts SET answers=NULL", "job_offers SET body=NULL")) {
                db.update("UPDATE " + change + " WHERE application_id IN (SELECT id FROM applications WHERE candidate_id=?)", id);
            }
            db.update("UPDATE applications SET rejection_reason='anonymisé' WHERE candidate_id=? AND rejected_at IS NOT NULL", id);
            db.update("UPDATE candidates SET name=NULL, email=NULL, phone=NULL, fingerprint=NULL, cv_key=NULL, skills=NULL, talent_tags=NULL, anonymized_at=now() WHERE id=?", id);
        }
    }
}
