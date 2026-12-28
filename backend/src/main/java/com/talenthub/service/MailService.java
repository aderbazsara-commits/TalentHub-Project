package com.talenthub.service;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/** Envoie un e-mail et le rattache à la candidature avec son statut de remise. */
@Service
public class MailService {
    private record Draft(int id, String from, String to, String subject, String text) {}

    private final TenantDb tenant;
    private final JavaMailSender sender;
    private final String defaultFrom;

    public MailService(TenantDb tenant, JavaMailSender sender, @Value("${app.mail.from:recrutement@talenthub.test}") String defaultFrom) {
        this.tenant = tenant;
        this.sender = sender;
        this.defaultFrom = defaultFrom;
    }

    private static String render(String template, java.util.Map<String, Object> row, String link) {
        return template.replace("{{nom}}", String.valueOf(row.get("name")))
            .replace("{{offre}}", String.valueOf(row.get("title")))
            .replace("{{entreprise}}", String.valueOf(row.getOrDefault("company_name", "")))
            .replace("{{lien}}", link);
    }

    private static String resolveTemplateName(String subject) {
        String s = subject.toLowerCase(java.util.Locale.ROOT);
        if (s.contains("candidature reçue")) return "reception";
        if (s.equals("votre candidature") || s.contains("refus")) return "refus";
        if (s.contains("entretien")) return "entretien";
        if (s.contains("test")) return "test";
        if (s.contains("promesse") || s.contains("offre d'embauche")) return "promesse";
        if (s.contains("partage") || s.contains("consentement")) return "partage";
        return "";
    }

    @Async
    public void send(int company, int application, String subject, String body) {
        Draft draft = tenant.in(company, db -> {
            var rows = db.queryForList("""
                SELECT k.name, k.email, o.title, c.name AS company_name, c.email_domain, c.dkim_verified
                FROM applications a
                JOIN candidates k ON k.id=a.candidate_id
                JOIN offers o ON o.id=a.offer_id
                JOIN companies c ON c.id=a.company_id
                WHERE a.id=? AND k.email IS NOT NULL
                """, application);
            if (rows.isEmpty()) return null;
            var row = rows.get(0);
            String title = subject + " : " + row.get("title");
            String text = "Bonjour " + row.get("name") + ",\n\n" + body;
            String name = resolveTemplateName(subject);
            var custom = name.isEmpty() ? java.util.List.<java.util.Map<String, Object>>of()
                : db.queryForList("SELECT subject, body FROM templates WHERE name=? ORDER BY id DESC LIMIT 1", name);
            if (!custom.isEmpty()) {
                int at = body.indexOf("http");
                String link = at < 0 ? "" : body.substring(at);
                title = render((String) custom.get(0).get("subject"), row, link);
                text = render((String) custom.get(0).get("body"), row, link);
            }
            String domain = row.get("email_domain") == null ? "" : String.valueOf(row.get("email_domain")).trim();
            String from = !domain.isEmpty() ? "recrutement@" + domain : defaultFrom;
            int id = db.queryForObject("INSERT INTO messages(company_id,application_id,channel,rendered,recipient,delivery_status) VALUES (?,?,'e-mail',?,?,'en attente') RETURNING id",
                Integer.class, company, application, title + "\n\n" + text, row.get("email"));
            return new Draft(id, from, (String) row.get("email"), title, text);
        });
        if (draft == null) return;
        String status = "envoyé";
        try {
            var message = new SimpleMailMessage();
            message.setFrom(draft.from());
            message.setTo(draft.to());
            message.setSubject(draft.subject());
            message.setText(draft.text());
            sender.send(message);
        } catch (MailException e) {
            LoggerFactory.getLogger(MailService.class).error("Envoi impossible", e);
            status = "échec";
        }
        String result = status;
        tenant.in(company, db -> db.update("UPDATE messages SET delivery_status=? WHERE id=?", result, draft.id()));
    }
}
