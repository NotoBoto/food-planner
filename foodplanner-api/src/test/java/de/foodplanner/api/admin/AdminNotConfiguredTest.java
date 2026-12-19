package de.foodplanner.api.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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

import de.foodplanner.infrastructure.PostgresTestConfiguration;

/** Ohne {@code admin.key} ist der Admin-Bereich gesperrt: jeder Aufruf 503, auch mit Header (§5.3). */
@SpringBootTest(properties = "admin.key=")
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class AdminNotConfiguredTest {

    @Autowired
    MockMvc mockMvc;

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/admin/review", "/api/v1/admin/review/categories", "/api/v1/admin/unmatched"})
    void everyAdminCallIs503ProblemDetail(String path) throws Exception {
        mockMvc.perform(get(path).header("X-Admin-Key", "irgendwas"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().doesNotExist("WWW-Authenticate"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(content().json("""
                        {"title":"Admin-Zugang nicht eingerichtet","status":503,
                         "detail":"Auf dem Server ist kein Admin-Schlüssel gesetzt (ADMIN_KEY).","instance":"%s"}"""
                        .formatted(path), JsonCompareMode.STRICT));
    }

    @Test
    void emptyHeaderDoesNotMatchAnEmptyKey() throws Exception {
        mockMvc.perform(get("/api/v1/admin/review").header("X-Admin-Key", ""))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void publicEndpointsStillWork() throws Exception {
        mockMvc.perform(get("/api/v1/products/search"))
                .andExpect(status().isOk());
    }
}
