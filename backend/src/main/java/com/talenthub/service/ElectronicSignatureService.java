package com.talenthub.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Port d'intégration de signature électronique (D6).
 * Génère un identifiant d'enveloppe et une empreinte SHA-256 immuable du document d'offre.
 * Prêt à être branché sur un prestataire externe (Yousign, DocuSign).
 */
@Service
public class ElectronicSignatureService {
    public record Envelope(String envelopeId, String provider, String sha256) {}

    public Envelope createEnvelope(String documentBody, String provider) {
        String safeProvider = (provider == null || provider.isBlank()) ? "interne" : provider.trim().toLowerCase();
        String hash = sha256(documentBody == null ? "" : documentBody);
        String envelopeId = "env-" + UUID.randomUUID();
        return new Envelope(envelopeId, safeProvider, hash);
    }

    public static String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
