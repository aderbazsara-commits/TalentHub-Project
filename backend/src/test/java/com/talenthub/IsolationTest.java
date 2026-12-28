package com.talenthub;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Nécessite Docker (PostgreSQL 15 sur 5433 + Mailpit).
 * Vérifie l'étanchéité inter-entreprises sur les points d'entrée critiques.
 */
@SpringBootTest
@AutoConfigureMockMvc
class IsolationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void uneEntrepriseNeVoitPasLesCandidaturesDUneAutre() throws Exception {
        long unique = System.currentTimeMillis();
        JsonNode firstOffer = read(mvc.perform(get("/api/v1/offers")).andReturn().getResponse().getContentAsString()).get(0);
        int offer = firstOffer.get("id").asInt();
        // gère les offres ayant des questions de présélection
        JsonNode qNode = read(mvc.perform(get("/api/v1/offers/" + offer + "/questions")).andReturn().getResponse().getContentAsString());
        List<String> answers = new ArrayList<>();
        for (int i = 0; i < qNode.size(); i++) answers.add("\"Oui\"");

        String body = """
            {"name":"Test Iso","email":"t%d@test.ma","phone":"06%08d","city":"Rabat","years":"3","skills":"javascript, react","cover_letter":"Motivé","salary":"12000","consent":true,"answers":[%s]}
            """.formatted(unique, unique % 100_000_000, String.join(",", answers));
        var created = mvc.perform(post("/api/v1/offers/" + offer + "/applications").contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertEquals(200, created.getStatus(), created.getContentAsString());
        int id = read(created.getContentAsString()).get("id").asInt();

        // choisit obligatoirement un recruteur d'une AUTRE entreprise que celle qui gère l'offre
        String atlas = token("rh@atlas.test");
        String nord = token("rh@nord.test");
        boolean atlasOwns = false;
        for (JsonNode o : read(mvc.perform(get("/api/v1/offers/manage").header("Authorization", atlas)).andReturn().getResponse().getContentAsString())) {
            if (o.get("id").asInt() == offer) { atlasOwns = true; break; }
        }
        String other = atlasOwns ? nord : atlas;

        var list = mvc.perform(get("/api/v1/applications").header("Authorization", other)).andReturn().getResponse().getContentAsString();
        for (JsonNode application : read(list)) assertNotEquals(id, application.get("id").asInt());

        var patch = mvc.perform(patch("/api/v1/applications/" + id).header("Authorization", other).contentType(MediaType.APPLICATION_JSON).content("{\"score\":10}")).andReturn().getResponse();
        assertEquals(404, patch.getStatus());

        var cvLink = mvc.perform(get("/api/v1/applications/" + id + "/cv-link").header("Authorization", other)).andReturn().getResponse();
        assertEquals(404, cvLink.getStatus());

        var activity = mvc.perform(get("/api/v1/applications/" + id + "/activity").header("Authorization", other)).andReturn().getResponse();
        assertEquals(404, activity.getStatus());

        var messages = mvc.perform(post("/api/v1/applications/" + id + "/messages").header("Authorization", other).contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"test\"}")).andReturn().getResponse();
        assertEquals(404, messages.getStatus());

        var notes = mvc.perform(post("/api/v1/applications/" + id + "/notes").header("Authorization", other).contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"test\"}")).andReturn().getResponse();
        assertEquals(404, notes.getStatus());

        var searchRes = mvc.perform(get("/api/v1/candidates/search?q=t" + unique + "@test.ma").header("Authorization", other)).andReturn().getResponse();
        assertEquals(200, searchRes.getStatus());
        assertEquals(0, read(searchRes.getContentAsString()).get("total").asInt());

        // un recruteur ne peut pas accéder à la console platform superadmin
        var platform = mvc.perform(get("/api/v1/platform/tenants").header("Authorization", other)).andReturn().getResponse();
        assertEquals(403, platform.getStatus());
    }

    @Test
    void superadminAccedeALaPlateformeMaisPasUnAdminEntreprise() throws Exception {
        String admin = token("admin@atlas.test");
        assertEquals(403, mvc.perform(get("/api/v1/platform/tenants").header("Authorization", admin)).andReturn().getResponse().getStatus());
        String superadmin = token("platform@talenthub.test");
        assertEquals(200, mvc.perform(get("/api/v1/platform/tenants").header("Authorization", superadmin)).andReturn().getResponse().getStatus());
    }

    private String token(String email) throws Exception {
        var response = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"" + email + "\",\"password\":\"Demo1234!\"}")).andReturn().getResponse().getContentAsString();
        return "Bearer " + read(response).get("access_token").asText();
    }

    private JsonNode read(String content) throws Exception { return json.readTree(content); }
}
