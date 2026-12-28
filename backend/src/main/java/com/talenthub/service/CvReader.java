package com.talenthub.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;

/**
 * Extraction d'un CV PDF, DOCX ou image (via OCR Tesseract optionnel).
 * Extrait : identité, coordonnées, compétences normalisées, expériences, formations, langues, ville, niveau.
 * Le candidat vérifie toujours le résultat avant envoi (échec gracieux vers la saisie manuelle).
 */
public final class CvReader {
    private static final List<String> SKILLS = List.of(
        "javascript", "js", "typescript", "ts", "react", "reactjs", "vue", "vuejs", "angular",
        "node", "nodejs", "java", "spring", "springboot", "python", "php", "laravel", "symfony",
        "sql", "mysql", "postgresql", "postgres", "mongodb", "redis", "docker", "kubernetes", "k8s",
        "aws", "git", "ci/cd", "figma", "agile", "scrum", "rest");

    private static final List<String> CITIES = List.of(
        "Casablanca", "Rabat", "Marrakech", "Fès", "Fes", "Tanger", "Agadir", "Meknès", "Meknes",
        "Oujda", "Kénitra", "Kenitra", "Tétouan", "Tetouan", "Salé", "Sale",
        "Paris", "Lyon", "Marseille", "Toulouse", "Bordeaux", "Lille", "Nantes", "Bruxelles", "Genève", "Montréal");

    private static final List<String> LANGUAGES = List.of(
        "français", "francais", "french", "anglais", "english", "arabe", "arabic",
        "espagnol", "spanish", "allemand", "german", "italien", "italian", "amazigh");

    private CvReader() {}

    public static String text(byte[] data) throws IOException {
        return text(data, System.getenv().getOrDefault("TESSERACT_CMD", "tesseract"));
    }

    public static String text(byte[] data, String tesseractCmd) throws IOException {
        if (isPdf(data)) {
            try (var pdf = Loader.loadPDF(data)) {
                return new PDFTextStripper().getText(pdf);
            }
        }
        if (isDocx(data)) {
            try (var extractor = new XWPFWordExtractor(new XWPFDocument(new ByteArrayInputStream(data)))) {
                return extractor.getText();
            }
        }
        if (isImage(data)) {
            return ocrImage(data, tesseractCmd);
        }
        throw new IOException("Format non pris en charge (PDF, DOCX, PNG ou JPEG)");
    }

    public static boolean isPdf(byte[] data) {
        return data != null && data.length > 4 && data[0] == '%' && data[1] == 'P';
    }

    public static boolean isDocx(byte[] data) {
        return data != null && data.length > 2 && data[0] == 'P' && data[1] == 'K';
    }

    public static boolean isPng(byte[] data) {
        return data != null && data.length > 8
            && (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G';
    }

    public static boolean isJpeg(byte[] data) {
        return data != null && data.length > 3
            && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF;
    }

    public static boolean isImage(byte[] data) {
        return isPng(data) || isJpeg(data);
    }

    /** Appelle Tesseract si présent sur la machine ; sinon lève une IOException explicite. */
    private static String ocrImage(byte[] data, String cmd) throws IOException {
        Path temp = Files.createTempFile("talenthub-ocr-", isPng(data) ? ".png" : ".jpg");
        try {
            Files.write(temp, data);
            ProcessBuilder pb = new ProcessBuilder(cmd, temp.toString(), "stdout", "-l", "fra+eng");
            pb.redirectErrorStream(false);
            Process process = pb.start();
            byte[] out = process.getInputStream().readAllBytes();
            boolean finished = process.waitFor(15, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IOException("OCR dépassé (15 s) : veuillez remplir le formulaire manuellement.");
            }
            if (process.exitValue() != 0) {
                throw new IOException("OCR indisponible (exit " + process.exitValue() + ") : veuillez remplir manuellement.");
            }
            return new String(out, StandardCharsets.UTF_8);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("OCR interrompu", e);
        } catch (IOException e) {
            throw new IOException("OCR indisponible pour cette image (installez Tesseract) : veuillez saisir manuellement.", e);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public static Map<String, Object> extract(String text) {
        return extract(text, null);
    }

    public static Map<String, Object> extract(String text, Map<String, String> customSynonyms) {
        String safeText = text == null ? "" : text;
        String lower = safeText.toLowerCase(Locale.ROOT);

        var normalizedSkills = new LinkedHashSet<String>();
        var candidatesSkills = new LinkedHashSet<>(SKILLS);
        if (customSynonyms != null) {
            candidatesSkills.addAll(customSynonyms.keySet());
            candidatesSkills.addAll(customSynonyms.values());
        }
        for (String s : candidatesSkills) {
            if (s.isBlank()) continue;
            if (Pattern.compile("(?<![\\p{L}\\d])" + Pattern.quote(s.toLowerCase(Locale.ROOT)) + "(?![\\p{L}\\d+#])").matcher(lower).find()) {
                normalizedSkills.add(Matching.normalize(s, customSynonyms));
            }
        }

        String years = first("\\d{1,2}(?=\\s*(ans?|années?|years?)(\\s+d|\\s+of|\\b))", lower);
        int yearsNum = years.isEmpty() ? 0 : Integer.parseInt(years);
        String level = yearsNum >= 6 ? "senior" : yearsNum >= 2 ? "confirme" : "junior";

        String city = CITIES.stream()
            .filter(c -> Pattern.compile("(?<![\\p{L}])" + Pattern.quote(c.toLowerCase(Locale.ROOT)) + "(?![\\p{L}])").matcher(lower).find())
            .findFirst().orElse("");

        var languages = LANGUAGES.stream()
            .filter(l -> Pattern.compile("(?<![\\p{L}])" + Pattern.quote(l) + "(?![\\p{L}])").matcher(lower).find())
            .map(CvReader::canonicalLanguage)
            .distinct()
            .toList();

        var experiences = extractSectionLines(safeText, "(exp[ée]rience|parcours|experience|emplois?)");
        var educations = extractSectionLines(safeText, "(formation|[ée]ducation|dipl[ôo]mes?|etudes?|academic)");

        String salary = first("(?<=\\b)(\\d{4,6})(?=\\s*(mad|dh|dhs|eur|€)\\b)", lower);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", safeText.lines().map(String::trim).filter(l -> !l.isEmpty()).findFirst().orElse(""));
        result.put("email", first("[\\w.+-]+@[\\w-]+\\.[\\w.]+", safeText));
        result.put("phone", first("(\\+212|\\+33|0)[ .-]?[5-7]([ .-]?\\d){8}", safeText));
        result.put("city", city);
        result.put("years", years);
        result.put("level", level);
        result.put("salary", salary);
        result.put("skills", String.join(", ", normalizedSkills));
        result.put("languages", languages);
        result.put("experiences", experiences);
        result.put("educations", educations);
        return result;
    }

    private static List<String> extractSectionLines(String text, String headingRegex) {
        var lines = text.lines().map(String::trim).toList();
        var extracted = new ArrayList<String>();
        boolean inSection = false;
        Pattern heading = Pattern.compile("^" + headingRegex + "\\s*:?\\s*$", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        Pattern anyHeading = Pattern.compile("^(exp[ée]rience|parcours|formation|[ée]ducation|comp[ée]tences|skills|langues|languages|projets|contact|profil|r[ée]sum[ée]|divers|centres d'int[ée]r[êe]t)\\s*:?\\s*$", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        for (String line : lines) {
            if (line.isEmpty()) continue;
            if (heading.matcher(line).matches()) {
                inSection = true;
                continue;
            }
            if (inSection && anyHeading.matcher(line).matches()) break;
            if (inSection && extracted.size() < 12) extracted.add(line);
        }
        if (extracted.isEmpty()) {
            // fallback : repère les lignes contenant une période d'année (2018-2022 ou 2021)
            for (String line : lines) {
                if (headingRegex.contains("formation") && Pattern.compile("(master|licence|bac\\+|ing[ée]nieur|bachelor|phd|dipl[ôo]me)", Pattern.CASE_INSENSITIVE).matcher(line).find()) {
                    extracted.add(line);
                } else if (headingRegex.contains("exp") && Pattern.compile("20\\d{2}\\s*[-–àa]\\s*(20\\d{2}|pr[ée]sent|actuel)", Pattern.CASE_INSENSITIVE).matcher(line).find()) {
                    extracted.add(line);
                }
                if (extracted.size() >= 8) break;
            }
        }
        return extracted;
    }

    private static String canonicalLanguage(String raw) {
        return switch (raw) {
            case "français", "francais", "french" -> "français";
            case "anglais", "english" -> "anglais";
            case "arabe", "arabic" -> "arabe";
            case "espagnol", "spanish" -> "espagnol";
            case "allemand", "german" -> "allemand";
            case "italien", "italian" -> "italien";
            default -> raw;
        };
    }

    private static String first(String regex, String text) {
        var matcher = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text);
        return matcher.find() ? matcher.group() : "";
    }
}
