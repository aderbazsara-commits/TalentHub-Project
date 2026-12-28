package com.talenthub.web;

import com.talenthub.service.Antivirus;
import com.talenthub.service.CvReader;
import com.talenthub.service.SkillDictionaryService;
import java.io.IOException;
import java.util.Base64;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class CvController {
    record Upload(String file) {}

    private final Antivirus antivirus;
    private final SkillDictionaryService skillsDict;
    private final String tesseractCmd;

    public CvController(Antivirus antivirus, SkillDictionaryService skillsDict, @Value("${app.ocr.tesseract-cmd:tesseract}") String tesseractCmd) {
        this.antivirus = antivirus;
        this.skillsDict = skillsDict;
        this.tesseractCmd = tesseractCmd;
    }

    @PostMapping("/api/v1/cv/parse")
    Map<String, Object> parse(@RequestBody Upload upload) {
        if (upload.file() == null || upload.file().length() > 7_000_000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Fichier absent ou supérieur à 5 Mo");
        try {
            byte[] data = Base64.getDecoder().decode(upload.file());
            antivirus.check(data);
            String text = CvReader.text(data, tesseractCmd);
            return CvReader.extract(text, skillsDict.getSynonyms());
        } catch (ResponseStatusException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage() != null && e.getMessage().contains("OCR") ? e.getMessage() : "CV illisible (PDF, DOCX ou image) : remplissez le formulaire manuellement.");
        }
    }
}
