package de.foodplanner.api.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import de.foodplanner.infrastructure.PostgresTestConfiguration;

/**
 * Leerzeichen am Rand von {@code ADMIN_KEY}, etwa aus einer {@code .env}, zählen nicht (§5.3). Über HTTP ließen sie sich
 * nie schicken, weil sie laut RFC 9110 §5.5 nicht zum Header-Wert gehören. Das {@code \ } schützt das führende
 * Leerzeichen vor dem Properties-Format.
 */
@SpringBootTest(properties = "admin.key=\\ " + ReviewTestData.KEY + " ")
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class AdminKeyWithSpacesTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    AdminProperties properties;

    @Test
    void keyIsStoredWithoutSurroundingSpaces() {
        assertThat(properties.key()).isEqualTo(ReviewTestData.KEY);
    }

    @Test
    void headerWithoutSpacesPasses() throws Exception {
        mockMvc.perform(get("/api/v1/admin/review").header(AdminKeyFilter.HEADER, ReviewTestData.KEY))
                .andExpect(status().isOk());
    }

    @Test
    void onlySpacesMeansNotConfigured() {
        assertThat(new AdminProperties("   ").configured()).isFalse();
        assertThat(new AdminProperties("").configured()).isFalse();
        assertThat(new AdminProperties(null).configured()).isFalse();
    }
}
