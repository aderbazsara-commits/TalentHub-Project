package com.talenthub.service;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Journal d'audit centralisé et immuable (les droits UPDATE/DELETE sont révoqués pour talenthub_app).
 */
@Service
public class AuditService {
    private final TenantDb tenant;
    private final JdbcTemplate adminJdbc;

    public AuditService(TenantDb tenant, JdbcTemplate adminJdbc) {
        this.tenant = tenant;
        this.adminJdbc = adminJdbc;
    }

    public void record(int companyId, Integer actorId, String action, String resource) {
        record(companyId, actorId, action, resource, null, null);
    }

    public void record(int companyId, Integer actorId, String action, String resource, String detailsJson, String ip) {
        try {
            tenant.in(companyId, db -> db.update(
                "INSERT INTO audit_log(company_id, actor_id, action, resource, details, ip_address) VALUES (?,?,?,?,?::jsonb,?)",
                companyId, actorId, action, resource, detailsJson, ip));
        } catch (Exception e) {
            LoggerFactory.getLogger(AuditService.class).warn("Audit fallback for company={} action={}: {}", companyId, action, e.getMessage());
            adminJdbc.update(
                "INSERT INTO audit_log(company_id, actor_id, action, resource, details, ip_address) VALUES (?,?,?,?,?::jsonb,?)",
                companyId, actorId, action, resource, detailsJson, ip);
        }
    }
}
