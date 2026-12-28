package com.talenthub.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class CvReaderTest {
    @Test
    void extraitLesChamps() {
        var cv = CvReader.extract("Sara Alami\nsara@test.ma\n0612345678\nCasablanca\n4 ans d’expérience en Java et React\n14000 MAD");
        assertEquals("Sara Alami", cv.get("name"));
        assertEquals("4", cv.get("years"));
        assertEquals("Casablanca", cv.get("city"));
        assertEquals("confirme", cv.get("level"));
        assertEquals("14000", cv.get("salary"));
        String skills = String.valueOf(cv.get("skills"));
        assertTrue(skills.contains("java"));
        assertTrue(skills.contains("react"));
    }

    @Test
    void extraitExperiencesFormationsEtLangues() {
        String raw = """
            Youssef Benali
            youssef@mail.ma
            +212 6 11 22 33 44
            Rabat
            Expérience
            2021-2025 Développeur Full-Stack chez Atlas Digital (React, Spring Boot, PostgreSQL)
            2019-2021 Développeur Java chez TechCorp
            Formation
            Master Génie Logiciel - ENSIAS
            Langues
            Français, Anglais, Arabe
            """;
        var cv = CvReader.extract(raw);
        assertEquals("Rabat", cv.get("city"));
        @SuppressWarnings("unchecked")
        List<String> experiences = (List<String>) cv.get("experiences");
        @SuppressWarnings("unchecked")
        List<String> educations = (List<String>) cv.get("educations");
        @SuppressWarnings("unchecked")
        List<String> languages = (List<String>) cv.get("languages");
        assertEquals(2, experiences.size());
        assertEquals(1, educations.size());
        assertTrue(languages.containsAll(List.of("français", "anglais", "arabe")));
    }

    @Test
    void detecteImagesEtRepliGracieuxSansTesseract() {
        byte[] fakePng = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0};
        assertTrue(CvReader.isImage(fakePng));
        assertThrows(java.io.IOException.class, () -> CvReader.text(fakePng, "tesseract-inexistant-cmd"));
    }
}
