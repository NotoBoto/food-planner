package de.foodplanner.api.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import de.foodplanner.infrastructure.PostgresTestConfiguration;

/** Durchsetzung von {@code X-Admin-Key} bei gesetztem {@code admin.key} (§5.3). */
@SpringBootTest(properties = "admin.key=" + ReviewTestData.KEY)
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, ReviewTestData.class})
@Transactional
class AdminKeyFilterTest {

    @Autowired
    MockMvc mockMvc;

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/admin/review", "/api/v1/admin/review/categories", "/api/v1/admin/unmatched"})
    void missingHeaderIs401ProblemDetail(String path) throws Exception {
        mockMvc.perform(get(path))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "X-Admin-Key"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(content().json("""
                        {"title":"Nicht angemeldet","status":401,
                         "detail":"Der Admin-Schlüssel fehlt oder ist falsch.","instance":"%s"}""".formatted(path),
                        JsonCompareMode.STRICT));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "falsch", "test-schluessel ", "TEST-SCHLUESSEL", "test-schluessel-und-mehr"})
    void wrongHeaderIs401(String key) throws Exception {
        mockMvc.perform(get("/api/v1/admin/review").header("X-Admin-Key", key))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title").value("Nicht angemeldet"));
    }

    @Test
    void rightHeaderPassesThrough() throws Exception {
        mockMvc.perform(get("/api/v1/admin/review").header("X-Admin-Key", ReviewTestData.KEY))
                .andExpect(status().isOk());
    }

    @Test
    void unknownAdminPathIs401NotNotFound() throws Exception {
        // Ohne Schlüssel verrät die API nicht, welche Admin-Adressen es gibt.
        mockMvc.perform(get("/api/v1/admin/gibt-es-nicht"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void publicEndpointsNeedNoKey() throws Exception {
        mockMvc.perform(get("/api/v1/products/search"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk());
    }
}
