package de.foodplanner.api.error;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.foodplanner.application.error.ResourceConflictException;
import de.foodplanner.infrastructure.PostgresTestConfiguration;

/** Form der Fehlerantworten über den echten Request-Pfad (§5, §7.4). */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, ApiErrorResponseTest.ErrorTriggerController.class})
class ApiErrorResponseTest {

    @Autowired
    MockMvc mockMvc;

    // ---------- 400: Bindung und Validierung ----------

    @Test
    void bindingErrorIs400ProblemDetailWithReadableMessage() throws Exception {
        assertProblem(mockMvc.perform(get("/api/v1/products/search").param("pageSize", "abc")),
                400, "Ungültige Anfrage")
                .andExpect(jsonPath("$.errors.pageSize").value("Ungültiger Wert."));
    }

    @Test
    void unknownSortIs400WithErrorsSort() throws Exception {
        assertProblem(mockMvc.perform(get("/api/v1/products/search").param("sort", "foo")),
                400, "Ungültige Anfrage")
                .andExpect(jsonPath("$.errors.sort").isNotEmpty());
    }

    @Test
    void constraintViolationIs400WithErrorsPageSize() throws Exception {
        assertProblem(mockMvc.perform(get("/api/v1/products/search").param("pageSize", "0")),
                400, "Ungültige Anfrage")
                .andExpect(jsonPath("$.errors.pageSize").isNotEmpty());
    }

    @Test
    void overflowingIdIs400WithErrorsId() throws Exception {
        assertProblem(mockMvc.perform(get("/api/v1/products/99999999999999999999")),
                400, "Ungültige Anfrage")
                .andExpect(jsonPath("$.errors.id").value("Ungültiger Wert."));
    }

    @Test
    void brokenJsonInBodyIs400WithoutErrors() throws Exception {
        assertProblem(mockMvc.perform(post("/api/v1/products/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keys\": [")),
                400, "Ungültige Anfrage")
                .andExpect(jsonPath("$.errors").doesNotExist());
    }

    // ---------- Spring-eigene Fehler ----------

    @Test
    void unknownUrlIs404WithGermanText() throws Exception {
        assertProblem(mockMvc.perform(get("/api/v1/gibt-es-nicht")), 404, "Nicht gefunden")
                .andExpect(jsonPath("$.detail").value("Diese Adresse gibt es nicht."));
    }

    @Test
    void nonNumericProductIdIsDeliberately404() throws Exception {
        // /products/{id:\d+} trifft "abc" nicht: bewusst 404 statt 400
        assertProblem(mockMvc.perform(get("/api/v1/products/abc")), 404, "Nicht gefunden");
    }

    @Test
    void wrongMethodIs405WithAllowHeader() throws Exception {
        assertProblem(mockMvc.perform(post("/api/v1/products/search")), 405, "Methode nicht erlaubt")
                .andExpect(header().string("Allow", containsString("GET")));
    }

    @Test
    void wrongContentTypeIs415() throws Exception {
        assertProblem(mockMvc.perform(post("/api/v1/products/batch")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("keys")),
                415, "Format nicht unterstützt")
                .andExpect(header().exists("Accept"));
    }

    // ---------- Eigene Exceptions ----------

    @Test
    void unknownProductIs404WithOwnTitle() throws Exception {
        assertProblem(mockMvc.perform(get("/api/v1/products/999999")), 404, "Produkt nicht gefunden");
    }

    @Test
    void conflictExceptionIs409WithReason() throws Exception {
        assertProblem(mockMvc.perform(get("/test-errors/conflict")),
                409, "Konflikt mit bestehender Ressource")
                .andExpect(jsonPath("$.reason").value("REFUSED_NO_PACKAGE_SIZE"));
    }

    @Test
    void unexpectedExceptionIs500WithoutInternals() throws Exception {
        assertProblem(mockMvc.perform(get("/test-errors/boom")), 500, "Interner Fehler")
                .andExpect(jsonPath("$.detail").value(not(containsString("geheim"))));
    }

    // ---------- Kein CORS ----------

    @Test
    void noCorsHeadersAreSent() throws Exception {
        mockMvc.perform(get("/api/v1/products/search").header("Origin", "http://fremde-seite.example"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    private static ResultActions assertProblem(ResultActions result, int status, String title) throws Exception {
        return result
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.title").value(title))
                .andExpect(jsonPath("$.detail").isNotEmpty());
    }

    /** Löst 409 und 500 aus, bis #24 echte Endpunkte dafür liefert. */
    @RestController
    @RequestMapping("/test-errors")
    static class ErrorTriggerController {

        @GetMapping("/conflict")
        String conflict() {
            throw new ResourceConflictException("Der Artikel hat keine Packungsgröße.", "REFUSED_NO_PACKAGE_SIZE");
        }

        @GetMapping("/boom")
        String boom() {
            throw new IllegalStateException("geheimes internes Detail");
        }
    }
}
