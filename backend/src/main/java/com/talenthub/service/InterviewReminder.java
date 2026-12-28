package com.talenthub.service;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Confirmation puis rappel (moins de 24 h avant) des entretiens choisis. */
@Component
public class InterviewReminder {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy 'à' HH:mm (z)").withZone(ZoneId.of("Africa/Casablanca"));
    private final JdbcTemplate db;
    private final MailService mail;
    private final JavaMailSender sender;

    public InterviewReminder(JdbcTemplate db, MailService mail, JavaMailSender sender) {
        this.db = db;
        this.mail = mail;
        this.sender = sender;
    }

    @Scheduled(initialDelay = 30_000, fixedDelay = 60_000)
    public void run() {
        process("confirmé", "notifié", "", "Entretien confirmé");
        process("notifié", "rappelé", " AND s.starts_at < now() + interval '24 hours'", "Rappel d’entretien");
    }

    private void process(String from, String to, String condition, String subject) {
        var rows = db.queryForList("SELECT i.id, i.company_id, i.application_id, i.video_url, s.starts_at FROM interviews i JOIN slots s ON s.interview_id=i.id AND s.chosen WHERE i.status=? AND s.starts_at > now()" + condition, from);
        for (var row : rows) {
            // le changement d'état précède l'envoi pour ne jamais envoyer deux fois
            if (db.update("UPDATE interviews SET status=? WHERE id=? AND status=?", to, row.get("id"), from) == 0) continue;
            String text = "Entretien le " + DATE.format(((java.sql.Timestamp) row.get("starts_at")).toInstant()) + ". " + String.valueOf(row.get("video_url"));
            mail.send((Integer) row.get("company_id"), (Integer) row.get("application_id"), subject, text);
            for (String email : db.queryForList("SELECT u.email FROM participants p JOIN users u ON u.id=p.user_id WHERE p.interview_id=?", String.class, row.get("id"))) {
                var message = new SimpleMailMessage();
                message.setFrom("recrutement@talenthub.test");
                message.setTo(email);
                message.setSubject(subject);
                message.setText(text);
                try { sender.send(message); }
                catch (MailException e) { LoggerFactory.getLogger(InterviewReminder.class).error("Envoi impossible", e); }
            }
        }
    }
}
