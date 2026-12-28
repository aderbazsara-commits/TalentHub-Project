package com.talenthub.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.talenthub.service.AuditService;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.HtmlUtils;

/**
 * A3 : Site carrière personnalisable par entreprise (domaine, slug, thème, langues),
 * rendu côté serveur (SSR HTML) avec SEO meta, hreflang et données structurées Schema.org JobPosting (JSON-LD).
 */
@RestController
public class CareerSiteController {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final AuditService audit;
    private final String frontendUrl;

    public CareerSiteController(
            JdbcTemplate jdbc,
            ObjectMapper json,
            AuditService audit,
            @Value("${app.frontend-url:http://localhost:5173}") String frontendUrl) {
        this.jdbc = jdbc;
        this.json = json;
        this.audit = audit;
        this.frontendUrl = frontendUrl.replaceAll("/+$", "");
    }

    @GetMapping("/api/v1/careers/{slugOrDomain}")
    Map<String, Object> siteJson(@PathVariable String slugOrDomain) {
        var company = findCompany(slugOrDomain);
        int id = ((Number) company.get("id")).intValue();
        var offers = jdbc.queryForList("""
            SELECT id, title, description, location, contract, min_years, salary_min, salary_max, currency, remote_policy, department, closes_on
            FROM offers
            WHERE company_id=? AND status='publiée' AND (closes_on IS NULL OR closes_on >= current_date)
            ORDER BY id DESC
            """, id);
        return Map.of("company", company, "offers", offers);
    }

    /** Page HTML rendue côté serveur (SSR) pour le référencement naturel (SEO). */
    @GetMapping(value = "/careers/{slugOrDomain}", produces = MediaType.TEXT_HTML_VALUE + ";charset=UTF-8")
    String siteHtml(@PathVariable String slugOrDomain, @RequestParam(defaultValue = "fr") String lang) {
        String safeLang = Set.of("fr", "ar", "en").contains(lang) ? lang : "fr";
        String dir = "ar".equals(safeLang) ? "rtl" : "ltr";
        var company = findCompany(slugOrDomain);
        int companyId = ((Number) company.get("id")).intValue();
        String name = esc(String.valueOf(company.get("name")));
        String title = esc(company.get("seo_title") != null ? String.valueOf(company.get("seo_title")) : "Carrières — " + company.get("name"));
        String desc = esc(company.get("seo_description") != null ? String.valueOf(company.get("seo_description")) : "Découvrez les offres d'emploi chez " + company.get("name"));
        String accent = extractAccent(company.get("theme"));
        String slug = esc(String.valueOf(company.get("career_slug")));

        var offers = jdbc.queryForList("""
            SELECT id, title, description, location, contract, salary_min, salary_max, currency, closes_on
            FROM offers
            WHERE company_id=? AND status='publiée' AND (closes_on IS NULL OR closes_on >= current_date)
            ORDER BY id DESC
            """, companyId);

        StringBuilder ldList = new StringBuilder();
        StringBuilder cards = new StringBuilder();
        for (int i = 0; i < offers.size(); i++) {
            var o = offers.get(i);
            int oid = ((Number) o.get("id")).intValue();
            if (i > 0) ldList.append(",");
            ldList.append(jobPostingJsonLd(o, String.valueOf(company.get("name")), slug));
            cards.append("<article style='border:1px solid #e2e8f0;border-radius:10px;padding:16px;margin-bottom:12px'>")
                 .append("<h2><a style='color:").append(accent).append("' href='/careers/").append(slug).append("/offers/").append(oid).append("?lang=").append(safeLang).append("'>")
                 .append(esc(String.valueOf(o.get("title")))).append("</a></h2>")
                 .append("<p>").append(esc(String.valueOf(o.get("location")))).append(" · ").append(esc(String.valueOf(o.get("contract")))).append("</p>")
                 .append("<p>").append(esc(String.valueOf(o.getOrDefault("description", "")))).append("</p>")
                 .append("<a href='").append(esc(frontendUrl)).append("/#offre-").append(oid).append("'>Postuler</a>")
                 .append("</article>");
        }

        return """
            <!doctype html>
            <html lang="%s" dir="%s">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>%s</title>
              <meta name="description" content="%s" />
              <meta property="og:title" content="%s" />
              <meta property="og:description" content="%s" />
              <meta property="og:type" content="website" />
              <link rel="canonical" href="/careers/%s" />
              <link rel="alternate" hreflang="fr" href="/careers/%s?lang=fr" />
              <link rel="alternate" hreflang="ar" href="/careers/%s?lang=ar" />
              <link rel="alternate" hreflang="en" href="/careers/%s?lang=en" />
              <script type="application/ld+json">[%s]</script>
            </head>
            <body style="font-family:system-ui,sans-serif;max-width:900px;margin:0 auto;padding:24px;color:#0f172a">
              <header style="border-bottom:3px solid %s;padding-bottom:12px;margin-bottom:24px">
                <h1>%s</h1>
                <p>%s</p>
                <nav><a href="?lang=fr">FR</a> · <a href="?lang=ar">AR</a> · <a href="?lang=en">EN</a></nav>
              </header>
              <main>%s</main>
            </body>
            </html>
            """.formatted(safeLang, dir, title, desc, title, desc, slug, slug, slug, slug, ldList, accent, name, desc, cards);
    }

    @GetMapping(value = "/careers/{slugOrDomain}/offers/{offerId}", produces = MediaType.TEXT_HTML_VALUE + ";charset=UTF-8")
    String offerHtml(@PathVariable String slugOrDomain, @PathVariable int offerId, @RequestParam(defaultValue = "fr") String lang) {
        String safeLang = Set.of("fr", "ar", "en").contains(lang) ? lang : "fr";
        String dir = "ar".equals(safeLang) ? "rtl" : "ltr";
        var company = findCompany(slugOrDomain);
        int companyId = ((Number) company.get("id")).intValue();
        var rows = jdbc.queryForList("""
            SELECT id, title, description, location, contract, min_years, salary_min, salary_max, currency, closes_on
            FROM offers WHERE id=? AND company_id=? AND status='publiée'
            """, offerId, companyId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Offre introuvable");
        var o = rows.get(0);
        String title = esc(o.get("title") + " — " + company.get("name"));
        String desc = esc(String.valueOf(o.getOrDefault("description", "")));
        String accent = extractAccent(company.get("theme"));
        String slug = esc(String.valueOf(company.get("career_slug")));
        String ld = jobPostingJsonLd(o, String.valueOf(company.get("name")), slug);

        return """
            <!doctype html>
            <html lang="%s" dir="%s">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>%s</title>
              <meta name="description" content="%s" />
              <meta property="og:title" content="%s" />
              <meta property="og:description" content="%s" />
              <script type="application/ld+json">%s</script>
            </head>
            <body style="font-family:system-ui,sans-serif;max-width:800px;margin:0 auto;padding:24px;color:#0f172a">
              <a href="/careers/%s?lang=%s">&larr; Toutes les offres</a>
              <h1 style="color:%s">%s</h1>
              <p><strong>%s</strong> · %s</p>
              <p>%s</p>
              <p><a style="background:%s;color:#fff;padding:10px 18px;border-radius:6px;text-decoration:none" href="%s/">Postuler maintenant</a></p>
            </body>
            </html>
            """.formatted(safeLang, dir, title, desc, title, desc, ld, slug, safeLang, accent, esc(String.valueOf(o.get("title"))),
                esc(String.valueOf(o.get("location"))), esc(String.valueOf(o.get("contract"))), desc, accent, esc(frontendUrl));
    }

    @PutMapping("/api/v1/admin/career-site")
    @PreAuthorize("hasRole('admin')")
    Map<String, Boolean> configure(@RequestBody Map<String, Object> body, @AuthenticationPrincipal Jwt jwt) {
        int company = ((Number) jwt.getClaim("company")).intValue();
        String slug = body.get("career_slug") == null ? null : String.valueOf(body.get("career_slug")).trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", "-");
        String domain = body.get("career_domain") == null ? null : String.valueOf(body.get("career_domain")).trim().toLowerCase(Locale.ROOT);
        String seoTitle = body.get("seo_title") == null ? null : String.valueOf(body.get("seo_title")).trim();
        String seoDesc = body.get("seo_description") == null ? null : String.valueOf(body.get("seo_description")).trim();
        String themeJson = null;
        if (body.get("theme") != null) {
            try { themeJson = json.writeValueAsString(body.get("theme")); }
            catch (JsonProcessingException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thème JSON invalide"); }
        }
        String[] langs = body.get("career_languages") instanceof List<?> list
            ? list.stream().map(String::valueOf).filter(l -> Set.of("fr", "ar", "en").contains(l)).toArray(String[]::new)
            : new String[]{"fr", "ar", "en"};

        jdbc.update("""
            UPDATE companies
            SET career_slug=COALESCE(NULLIF(?,''), career_slug),
                career_domain=NULLIF(?,''),
                seo_title=?,
                seo_description=?,
                theme=COALESCE(?::jsonb, theme),
                career_languages=?
            WHERE id=?
            """, slug, domain, seoTitle, seoDesc, themeJson, langs, company);
        audit.record(company, Integer.parseInt(jwt.getSubject()), "configuration site carrière", "company:" + company);
        return Map.of("ok", true);
    }

    private Map<String, Object> findCompany(String slugOrDomain) {
        var rows = jdbc.queryForList("""
            SELECT id, name, career_slug, career_domain, theme::text AS theme, array_to_string(career_languages, ',') AS languages, seo_title, seo_description
            FROM companies
            WHERE lower(career_slug)=lower(?) OR lower(career_domain)=lower(?)
            LIMIT 1
            """, slugOrDomain, slugOrDomain);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Site carrière introuvable");
        return rows.get(0);
    }

    private String jobPostingJsonLd(Map<String, Object> o, String companyName, String slug) {
        Map<String, Object> ld = new LinkedHashMap<>();
        ld.put("@context", "https://schema.org");
        ld.put("@type", "JobPosting");
        ld.put("title", o.get("title"));
        ld.put("description", o.get("description"));
        ld.put("employmentType", o.get("contract"));
        if (o.get("closes_on") != null) ld.put("validThrough", String.valueOf(o.get("closes_on")));
        ld.put("hiringOrganization", Map.of("@type", "Organization", "name", companyName));
        ld.put("jobLocation", Map.of("@type", "Place", "address", Map.of("@type", "PostalAddress", "addressLocality", String.valueOf(o.getOrDefault("location", "")))));
        if (o.get("salary_max") != null) {
            ld.put("baseSalary", Map.of(
                "@type", "MonetaryAmount",
                "currency", String.valueOf(o.getOrDefault("currency", "MAD")),
                "value", Map.of("@type", "QuantitativeValue", "minValue", o.getOrDefault("salary_min", o.get("salary_max")), "maxValue", o.get("salary_max"), "unitText", "MONTH")));
        }
        ld.put("url", frontendUrl + "/careers/" + slug + "/offers/" + o.get("id"));
        try { return json.writeValueAsString(ld); }
        catch (JsonProcessingException e) { return "{}"; }
    }

    private String extractAccent(Object rawTheme) {
        if (rawTheme == null) return "#0f4c81";
        try {
            var node = json.readTree(String.valueOf(rawTheme));
            if (node.has("accent") && node.get("accent").asText().matches("#[0-9a-fA-F]{6}")) return node.get("accent").asText();
        } catch (Exception ignored) {}
        return "#0f4c81";
    }

    private static String esc(String s) {
        return HtmlUtils.htmlEscape(s == null ? "" : s, "UTF-8");
    }
}
