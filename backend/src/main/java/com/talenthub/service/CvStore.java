package com.talenthub.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Stockage chiffré AES-256-GCM sur disque local (dossier « uploads »).
 * Compatible avec les fichiers CV et pièces jointes de notes.
 */
public final class CvStore {
    private static final Path FOLDER = Path.of("uploads");
    private static final byte[] MAGIC = {'T', 'H', '1'};

    private CvStore() {}

    /** AES-256-GCM. Changer FILE_KEY rend les anciens fichiers illisibles. */
    private static byte[] crypt(int mode, byte[] iv, byte[] data) {
        try {
            String secret = System.getenv().getOrDefault("FILE_KEY", System.getProperty("app.file.key", "cle-de-developpement-a-changer"));
            var key = new SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8)), "AES");
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, key, new GCMParameterSpec(128, iv));
            return cipher.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String save(byte[] data) {
        String ext = detectExtension(data);
        return save(data, ext);
    }

    public static String save(byte[] data, String ext) {
        String safeExt = ext != null && ext.matches("(pdf|docx|png|jpg|txt)") ? ext : "pdf";
        try {
            Files.createDirectories(FOLDER);
            String key = UUID.randomUUID() + "." + safeExt;
            byte[] iv = new byte[12];
            new SecureRandom().nextBytes(iv);
            var out = new java.io.ByteArrayOutputStream();
            out.write(MAGIC);
            out.write(iv);
            out.write(crypt(Cipher.ENCRYPT_MODE, iv, data));
            Files.write(FOLDER.resolve(key), out.toByteArray());
            return key;
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    public static byte[] read(String key) throws IOException {
        byte[] stored = Files.readAllBytes(path(key));
        // les fichiers enregistrés avant le chiffrement restent lisibles
        if (stored.length < 15 || !Arrays.equals(stored, 0, 3, MAGIC, 0, 3)) return stored;
        return crypt(Cipher.DECRYPT_MODE, Arrays.copyOfRange(stored, 3, 15), Arrays.copyOfRange(stored, 15, stored.length));
    }

    public static void delete(String key) {
        try { if (key != null) Files.deleteIfExists(path(key)); }
        catch (IOException e) { throw new UncheckedIOException(e); }
    }

    private static String detectExtension(byte[] data) {
        if (CvReader.isPdf(data)) return "pdf";
        if (CvReader.isDocx(data)) return "docx";
        if (CvReader.isPng(data)) return "png";
        if (CvReader.isJpeg(data)) return "jpg";
        return "pdf";
    }

    private static Path path(String key) {
        if (key == null || !key.matches("[0-9a-f-]{36}\\.(pdf|docx|png|jpg|txt)")) throw new IllegalArgumentException("Clé invalide");
        return FOLDER.resolve(key);
    }
}
