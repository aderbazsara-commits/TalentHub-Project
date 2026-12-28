package com.talenthub.web;

import com.talenthub.service.CvStore;
import com.talenthub.service.TenantDb;
import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class FileController {
    private final TenantDb tenant;
    private final JwtEncoder encoder;
    private final JwtDecoder decoder;

    public FileController(TenantDb tenant, JwtEncoder encoder, JwtDecoder decoder) {
        this.tenant = tenant;
        this.encoder = encoder;
        this.decoder = decoder;
    }

    /** Lien de téléchargement valable cinq minutes. */
    @GetMapping("/applications/{id}/cv-link")
    Map<String, String> link(@PathVariable int id, @AuthenticationPrincipal Jwt jwt) {
        int company = ((Number) jwt.getClaim("company")).intValue();
        String key = tenant.in(company, db -> {
            var keys = db.queryForList("SELECT k.cv_key FROM applications a JOIN candidates k ON k.id=a.candidate_id WHERE a.id=? AND k.cv_key IS NOT NULL", String.class, id);
            if (keys.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Aucun CV pour cette candidature");
            db.update("INSERT INTO audit_log(company_id,actor_id,action,resource) VALUES (?,?,'téléchargement du CV',?)", company, Integer.parseInt(jwt.getSubject()), "application:" + id);
            return keys.get(0);
        });
        var claims = JwtClaimsSet.builder().subject(key).claim("use", "file").expiresAt(Instant.now().plusSeconds(300)).build();
        return Map.of("url", "/api/v1/files/" + encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue());
    }

    @GetMapping("/files/{token:.+}")
    ResponseEntity<byte[]> download(@PathVariable String token) {
        try {
            Jwt jwt = decoder.decode(token);
            if (!"file".equals(jwt.getClaimAsString("use"))) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Lien invalide");
            String key = jwt.getSubject();
            return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"cv" + key.substring(key.lastIndexOf('.')) + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM).body(CvStore.read(key));
        } catch (JwtException | IOException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Lien expiré ou fichier absent");
        }
    }
}
