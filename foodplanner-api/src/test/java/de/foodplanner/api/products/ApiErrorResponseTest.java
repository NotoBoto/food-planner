package de.foodplanner.api.products;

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

import de.foodplanner.api.error.ResourceConflictException;
import de.foodplanner.api.error.ResourceNotFoundException;
import de.foodplanner.infrastructure.PostgresTestConfiguration;

/** Form der Fehlerantworten über den echten Request-Pfad (§5, §7.4). */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, ApiErrorResponseTest.ErrorTriggerController.class})
class ApiErrorResponseTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    void bindingErrorIs400ProblemDetailWithReadableMessage() throws Exception {
        assertProblem(mockMvc.perform(get("/api/v1/products/search").param("pageSize", "abc")), 400)
                .andExpect(jsonPath("$.errors.pageSize").value("Ungültiger Wert."));
    }

    @Test
    void unknownSortIs400WithErrorsSort() throws Exception {
        assertProblem(mockMvc.perform(get("/api/v1/products/search").param("sort", "foo")), 400)
                .andExpect(jsonPath("$.errors.sort").isNotEmpty());
    }

    @Test
    void constraintViolationIs400WithErrorsPageSize() throws Exception {
        assertProblem(mockMvc.perform(get("/api/v1/products/search").param("pageSize", "0")), 400)
                .andExpect(jsonPath("$.errors.pageSize").isNotEmpty());
    }

    @Test
    void unknownUrlIs404ProblemDetail() throws Exception {
        assertProblem(mockMvc.perform(get("/api/v1/gibt-es-nicht")), 404);
    }

    @Test
    void wrongMethodIs405ProblemDetail() throws Exception {
        assertProblem(mockMvc.perform(post("/api/v1/products/search")), 405);
    }

    @Test
    void notFoundExceptionIs404ProblemDetail() throws Exception {
        assertProblem(mockMvc.perform(get("/test-errors/not-found")), 404)
                .andExpect(jsonPath("$.detail").value("Das Produkt gibt es nicht."));
    }

    @Test
    void conflictExceptionIs409WithReason() throws Exception {
        assertProblem(mockMvc.perform(get("/test-errors/conflict")), 409)
                .andExpect(jsonPath("$.reason").value("REFUSED_NO_PACKAGE_SIZE"));
    }

    @Test
    void unexpectedExceptionIs500WithoutInternals() throws Exception {
        assertProblem(mockMvc.perform(get("/test-errors/boom")), 500)
                .andExpect(jsonPath("$.detail").value(not(containsString("geheim"))));
    }

    @Test
    void noCorsHeadersAreSent() throws Exception {
        mockMvc.perform(get("/api/v1/products/search").header("Origin", "http://fremde-seite.example"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    private static ResultActions assertProblem(ResultActions result, int status) throws Exception {
        return result
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.title").isNotEmpty())
                .andExpect(jsonPath("$.detail").isNotEmpty());
    }

    @RestController
    @RequestMapping("/test-errors")
    static class ErrorTriggerController {

        @GetMapping("/not-found")
        String notFound() {
            throw new ResourceNotFoundException("Das Produkt gibt es nicht.");
        }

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