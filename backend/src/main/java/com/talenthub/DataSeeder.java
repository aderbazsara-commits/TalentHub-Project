package com.talenthub;

import java.util.List;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Données de démonstration. Peut être relancé sans créer de doublons. */
@Component
public class DataSeeder implements CommandLineRunner {
    private final JdbcTemplate db;
    private final PasswordEncoder encoder;

    public DataSeeder(JdbcTemplate db, PasswordEncoder encoder) {
        this.db = db;
        this.encoder = encoder;
    }

    @Override
    @Transactional
    public void run(String... args) {
        Integer atlas = company("Atlas Digital");
        user(atlas, "rh@atlas.test", "recruteur");
        user(atlas, "manager@atlas.test", "manager");
        user(atlas, "tech@atlas.test", "manager");
        user(atlas, "admin@atlas.test", "admin");
        user(atlas, "platform@talenthub.test", "superadmin");
        Integer nord = company("Nord Conseil");
        user(nord, "rh@nord.test", "recruteur");
        user(nord, "manager@nord.test", "manager");
        db.update("UPDATE companies SET kind='cabinet' WHERE name='Nord Conseil'");
        if (db.queryForObject("SELECT count(*) FROM offers", Integer.class) == 0) {
            db.update("INSERT INTO offers(company_id,title,description,location,contract,status) VALUES (?,'Développeur full-stack','Applications web','Marrakech','CDI','publiée')", atlas);
        }
        // étapes et critères des offres qui n'en ont pas encore
        for (var offer : db.queryForList("SELECT id, company_id FROM offers o WHERE NOT EXISTS (SELECT 1 FROM stages s WHERE s.offer_id=o.id)")) {
            List<String> stages = List.of("Tri", "Entretien téléphonique", "Test", "Entretien", "Offre", "Embauche");
            for (int i = 0; i < stages.size(); i++) {
                db.update("INSERT INTO stages(company_id,offer_id,label,position) VALUES (?,?,?,?)", offer.get("company_id"), offer.get("id"), stages.get(i), i);
            }
            for (String skill : List.of("javascript", "react")) {
                db.update("INSERT INTO criteria(company_id,offer_id,label,weight,eliminatory) VALUES (?,?,?,10,?)", offer.get("company_id"), offer.get("id"), skill, skill.equals("javascript"));
            }
        }
    }

    private Integer company(String name) {
        db.update("INSERT INTO companies(name) SELECT ? WHERE NOT EXISTS (SELECT 1 FROM companies WHERE name=?)", name, name);
        return db.queryForObject("SELECT min(id) FROM companies WHERE name=?", Integer.class, name);
    }

    private void user(Integer company, String email, String role) {
        db.update("INSERT INTO users(company_id,email,password_hash,role) VALUES (?,?,?,?) ON CONFLICT (email) DO NOTHING", company, email, encoder.encode("Demo1234!"), role);
    }
}
