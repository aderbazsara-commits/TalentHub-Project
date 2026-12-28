package com.talenthub.web;

import com.talenthub.service.AuditService;
import com.talenthub.service.TenantDb;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** E5 : Abonnements par plan, quotas (offres, utilisateurs, candidatures), alertes et facturation récurrente. */
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('admin')")
public class SubscriptionController {
    record PlanSpec(String code, String label, int monthlyPriceCents, Integer maxOffers, Integer maxUsers, Integer maxApplications) {}

    public static final Map<String, PlanSpec> PLANS = Map.of(
        "essai", new PlanSpec("essai", "Essai gratuit", 0, 3, 5, 100),
        "starter", new PlanSpec("starter", "Starter", 49_000, 10, 10, 500),
        "pro", new PlanSpec("pro", "Pro", 149_000, 50, 30, 5_000),
        "enterprise", new PlanSpec("enterprise", "Enterprise", 399_000, null, null, null));

    private final JdbcTemplate jdbc;
    private final TenantDb tenant;
    private final AuditService audit;

    public SubscriptionController(JdbcTemplate jdbc, TenantDb tenant, AuditService audit) {
        this.jdbc = jdbc;
        this.tenant = tenant;
        this.audit = audit;
    }

    @GetMapping("/subscription")
    Map<String, Object> overview(@AuthenticationPrincipal Jwt jwt) {
        int company = company(jwt);
        return tenant.in(company, db -> {
            var c = db.queryForMap("SELECT plan, subscription_status, billing_cycle, billing_email, monthly_price_cents, max_offers, max_users, max_applications FROM companies WHERE id=?", company);
            int offersUsed = db.queryForObject("SELECT count(*) FROM offers WHERE status='publiée'", Integer.class);
            int usersUsed = db.queryForObject("SELECT count(*) FROM users", Integer.class);
            int appsUsed = db.queryForObject("SELECT count(*) FROM applications WHERE created_at >= date_trunc('month', now())", Integer.class);

            List<String> alerts = new ArrayList<>();
            checkAlert(alerts, "Offres actives", offersUsed, (Integer) c.get("max_offers"));
            checkAlert(alerts, "Utilisateurs", usersUsed, (Integer) c.get("max_users"));
            checkAlert(alerts, "Candidatures du mois", appsUsed, (Integer) c.get("max_applications"));

            return Map.of(
                "current", c,
                "usage", Map.of("offers", offersUsed, "users", usersUsed, "applications_month", appsUsed),
                "alerts", alerts,
                "plans", PLANS.values());
        });
    }

    @PostMapping("/subscription/plan")
    Map<String, Boolean> changePlan(@RequestBody Map<String, String> body, @AuthenticationPrincipal Jwt jwt) {
        String code = body.getOrDefault("plan", "").toLowerCase(Locale.ROOT);
        PlanSpec spec = PLANS.get(code);
        if (spec == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Plan inconnu (essai, starter, pro, enterprise)");
        int company = company(jwt);
        jdbc.update("""
            UPDATE companies
            SET plan=?, monthly_price_cents=?, max_offers=?, max_users=?, max_applications=?, subscription_status='active'
            WHERE id=?
            """, spec.code(), spec.monthlyPriceCents(), spec.maxOffers(), spec.maxUsers(), spec.maxApplications(), company);
        audit.record(company, Integer.parseInt(jwt.getSubject()), "changement d'abonnement", "plan:" + spec.code());
        return Map.of("ok", true);
    }

    @GetMapping("/invoices")
    List<Map<String, Object>> invoices(@AuthenticationPrincipal Jwt jwt) {
        return tenant.in(company(jwt), db -> db.queryForList(
            "SELECT id, number, period_start, period_end, amount_cents, currency, status, paid_at, created_at FROM invoices ORDER BY id DESC LIMIT 50"));
    }

    @PostMapping("/invoices/generate")
    Map<String, Object> generateInvoice(@AuthenticationPrincipal Jwt jwt) {
        int company = company(jwt);
        LocalDate start = LocalDate.now().withDayOfMonth(1);
        LocalDate end = start.plusMonths(1).minusDays(1);
        String number = "TH-" + company + "-" + start.getYear() + String.format("%02d", start.getMonthValue()) + "-" + UUID.randomUUID().toString().substring(0, 4).toUpperCase(Locale.ROOT);
        Integer amount = jdbc.queryForObject("SELECT monthly_price_cents FROM companies WHERE id=?", Integer.class, company);
        Integer id = tenant.in(company, db -> db.queryForObject(
            "INSERT INTO invoices(company_id,number,period_start,period_end,amount_cents,currency,status) VALUES (?,?,?,?,?,'MAD','emise') RETURNING id",
            Integer.class, company, number, start, end, amount == null ? 0 : amount));
        audit.record(company, Integer.parseInt(jwt.getSubject()), "génération facture", number);
        return Map.of("ok", true, "id", id, "number", number, "amount_cents", amount == null ? 0 : amount);
    }

    private void checkAlert(List<String> alerts, String label, int used, Integer max) {
        if (max == null || max <= 0) return;
        double ratio = (double) used / max;
        if (ratio >= 1.0) alerts.add(label + " : quota atteint (" + used + "/" + max + ")");
        else if (ratio >= 0.8) alerts.add(label + " : proche du quota (" + used + "/" + max + ")");
    }

    private static int company(Jwt jwt) { return ((Number) jwt.getClaim("company")).intValue(); }
}
