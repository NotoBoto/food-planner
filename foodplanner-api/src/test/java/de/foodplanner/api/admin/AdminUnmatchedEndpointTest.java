package de.foodplanner.api.admin;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import de.foodplanner.infrastructure.PostgresTestConfiguration;

/** Endpunktvertrag von {@code GET /api/v1/admin/unmatched} (§5.3, §5.4). Jeder Test rollt seine Daten zurück. */
@SpringBootTest(properties = "admin.key=" + ReviewTestData.KEY)
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, ReviewTestData.class})
@Transactional
class AdminUnmatchedEndpointTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ReviewTestData data;

    @Test
    void rowContract() throws Exception {
        long id = data.item("Unbekannter Artikel 500 g").price(249).searchState("NO_MATCH")
                .url("https://www.aldi-sued.de/de/p.unbekannter-artikel.2002.html").insert();

        unmatched().andExpect(status().isOk())
                .andExpect(content().json("""
                        {"items":[{"scrapedItemId":%d,"rawName":"Unbekannter Artikel 500 g","priceCents":249,
                          "sourceUrl":"https://www.aldi-sued.de/de/p.unbekannter-artikel.2002.html"}],
                         "page":1,"pageSize":20,"totalCount":1,"totalPages":1}""".formatted(id),
                        JsonCompareMode.STRICT));
    }

    @Test
    void onlyNoMatchRowsSortedById() throws Exception {
        long first = data.item("Erste").searchState("NO_MATCH").insert();
        for (String state : new String[] {"NOT_SEARCHED", "SEARCHED", "RESOLVED", "NOT_FOOD"}) {
            data.item(state).searchState(state).insert();
        }
        long second = data.item("Zweite").searchState("NO_MATCH").insert();

        unmatched().andExpect(jsonPath("$.items[*].scrapedItemId").value(contains((int) first, (int) second)));
    }

    @Test
    void paging() throws Exception {
        long[] ids = new long[3];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = data.item("Zeile " + i).searchState("NO_MATCH").insert();
        }

        unmatched("pageSize", "2", "page", "2")
                .andExpect(jsonPath("$.items[*].scrapedItemId").value(contains((int) ids[2])))
                .andExpect(jsonPath("$.totalCount").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));
        unmatched("pageSize", "2", "page", "3")
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.totalCount").value(3));
    }

    @Test
    void invalidPagingIs400() throws Exception {
        unmatched("page", "0").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.page").exists());
        unmatched("pageSize", "101").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.pageSize").exists());
    }

    private ResultActions unmatched(String... params) throws Exception {
        var request = get("/api/v1/admin/unmatched").header(AdminKeyFilter.HEADER, ReviewTestData.KEY);
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mockMvc.perform(request);
    }
}
