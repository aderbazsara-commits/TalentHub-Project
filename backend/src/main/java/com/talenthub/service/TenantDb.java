package com.talenthub.service;

import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Exécute une transaction limitée à une entreprise (sécurité par ligne de PostgreSQL). */
@Component
public class TenantDb {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public TenantDb(JdbcTemplate jdbc, TransactionTemplate transaction) {
        this.jdbc = jdbc;
        this.transaction = transaction;
    }

    public <T> T in(int company, Function<JdbcTemplate, T> work) {
        return transaction.execute(status -> {
            jdbc.execute("SET LOCAL ROLE talenthub_app");
            jdbc.queryForObject("SELECT set_config('app.company_id', ?, true)", String.class, String.valueOf(company));
            return work.apply(jdbc);
        });
    }
}
