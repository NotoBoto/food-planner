package de.foodplanner.api.admin;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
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

/**
 * Endpunktverträge von {@code GET /api/v1/admin/review} und {@code GET /api/v1/admin/review/categories} (§5.3, §5.4).
 * Jeder Test rollt seine Daten zurück.
 */
@SpringBootTest(properties = "admin.key=" + ReviewTestData.KEY)
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, ReviewTestData.class})
@Transactional
class AdminReviewEndpointTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ReviewTestData data;

    @Test
    void blockContract() throws Exception {
        long item = data.item("Milsani Fettarme Milch 1,5 % 1 l").price(109).category("Milch").unit("ML")
                .url("https://www.aldi-sued.de/de/p.milsani-fettarme-milch.1001.html")
                .imageUrl("https://www.aldi-sued.de/bild.jpg").insert();
        // Vier verschiedene Nährwerte, damit eine vertauschte Spalte auffällt; jeder mit Rundung HALF_UP.
        long best = data.candidate(item, "4061458000000", "0.9712", 1).name("Fettarme Milch").brand("Milsani")
                .packageGrams(1000, 1000).imageUrl("https://images.openfoodfacts.org/bild.jpg")
                .nutrition("3.45", "1.55", "4.84", "46.05").insert();
        long fromName = data.candidate(item, "4061458000001", "0.81", 2).name(null)
                .packageGrams(null, 1000).insert();
        long noSize = data.candidate(item, "4061458000002", "0.6", 3).packageGrams(null, null).insert();

        review().andExpect(status().isOk())
                .andExpect(content().json("""
                        {"items":[{"scrapedItemId":%d,"rawName":"Milsani Fettarme Milch 1,5 %% 1 l","priceCents":109,
                          "sourceUrl":"https://www.aldi-sued.de/de/p.milsani-fettarme-milch.1001.html",
                          "imageUrl":"https://www.aldi-sued.de/bild.jpg","unit":"ML",
                          "candidates":[
                           {"id":%d,"offCode":"4061458000000","name":"Fettarme Milch","brand":"Milsani",
                            "packageGrams":1000,"packageGramsFromScrapedName":false,"confidence":0.9712,
                            "offUrl":"https://world.openfoodfacts.org/product/4061458000000",
                            "protein100g":3.5,"fat100g":1.6,"carbs100g":4.8,"kcal100g":46.1,
                            "imageUrl":"https://images.openfoodfacts.org/bild.jpg"},
                           {"id":%d,"offCode":"4061458000001","name":null,"brand":null,
                            "packageGrams":1000,"packageGramsFromScrapedName":true,"confidence":0.81,
                            "offUrl":"https://world.openfoodfacts.org/product/4061458000001",
                            "protein100g":null,"fat100g":null,"carbs100g":null,"kcal100g":null,"imageUrl":null},
                           {"id":%d,"offCode":"4061458000002","name":"Kandidat 4061458000002","brand":null,
                            "packageGrams":null,"packageGramsFromScrapedName":false,"confidence":0.6,
                            "offUrl":"https://world.openfoodfacts.org/product/4061458000002",
                            "protein100g":null,"fat100g":null,"carbs100g":null,"kcal100g":null,"imageUrl":null}]}],
                         "page":1,"pageSize":20,"totalCount":1,"totalPages":1}"""
                        .formatted(item, best, fromName, noSize), JsonCompareMode.STRICT));
    }

    @Test
    void emptyQueueIsEmptyPage() throws Exception {
        review().andExpect(status().isOk())
                .andExpect(content().json("""
                        {"items":[],"page":1,"pageSize":20,"totalCount":0,"totalPages":0}""",
                        JsonCompareMode.STRICT));
    }

    @Test
    void unitMayBeMissing() throws Exception {
        long item = data.item("Ohne Einheit").unit(null).insert();
        data.candidate(item, "1", "0.7", 1).insert();

        review().andExpect(jsonPath("$.items[0].unit").value(nullValue()));
    }

    @Test
    void atMostFiveCandidatesInRankOrder() throws Exception {
        long item = data.item("Sechs Kandidaten").insert();
        // Absichtlich nicht in Rangfolge eingefügt; bei gleichem Rang entscheidet die ID.
        data.candidate(item, "r3", "0.83", 3).insert();
        data.candidate(item, "r1", "0.91", 1).insert();
        data.candidate(item, "r5a", "0.61", 5).insert();
        data.candidate(item, "r2", "0.87", 2).insert();
        data.candidate(item, "r4", "0.72", 4).insert();
        data.candidate(item, "r5b", "0.60", 5).insert();

        review().andExpect(jsonPath("$.items[0].candidates", hasSize(5)))
                .andExpect(jsonPath("$.items[0].candidates[*].offCode")
                        .value(contains("r1", "r2", "r3", "r4", "r5a")));
    }

    @Test
    void decidedCandidatesAndDecidedRowsAreHidden() throws Exception {
        long open = data.item("Offen").insert();
        data.candidate(open, "offen", "0.8", 1).insert();
        data.candidate(open, "abgelehnt", "0.95", 2).decided("REJECTED").insert();
        long approved = data.item("Freigegeben").insert();
        data.candidate(approved, "frei", "0.99", 1).decided("APPROVED").insert();
        data.candidate(approved, "rest", "0.7", 2).decided("REJECTED").insert();
        long none = data.item("Keiner passt").insert();
        data.candidate(none, "nein", "0.9", 1).decided("REJECTED").insert();
        data.item("Ohne Kandidaten").insert();

        review().andExpect(jsonPath("$.totalCount").value(1))
                .andExpect(jsonPath("$.items[0].scrapedItemId").value(open))
                .andExpect(jsonPath("$.items[0].candidates[*].offCode").value(contains("offen")));
    }

    @Test
    void blocksAreSortedByBestOpenCandidateThenId() throws Exception {
        long low = data.item("Niedrig").insert();
        data.candidate(low, "a", "0.6", 1).insert();
        long tieFirst = data.item("Gleichstand 1").insert();
        data.candidate(tieFirst, "b", "0.8", 1).insert();
        long high = data.item("Hoch").insert();
        data.candidate(high, "c", "0.95", 1).insert();
        long tieSecond = data.item("Gleichstand 2").insert();
        data.candidate(tieSecond, "d", "0.8", 1).insert();
        // Der bessere Kandidat ist entschieden und zählt nicht mehr.
        data.candidate(low, "e", "0.99", 2).decided("REJECTED").insert();

        review().andExpect(jsonPath("$.items[*].scrapedItemId")
                .value(contains((int) high, (int) tieFirst, (int) tieSecond, (int) low)));
    }

    @Test
    void orderIsStableAcrossPages() throws Exception {
        long[] ids = new long[5];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = data.item("Zeile " + i).insert();
            data.candidate(ids[i], "x" + i, "0.8", 1).insert();
        }

        review("pageSize", "2").andExpect(jsonPath("$.items[*].scrapedItemId")
                        .value(contains((int) ids[0], (int) ids[1])))
                .andExpect(jsonPath("$.totalCount").value(5))
                .andExpect(jsonPath("$.totalPages").value(3));
        review("pageSize", "2", "page", "2").andExpect(jsonPath("$.items[*].scrapedItemId")
                .value(contains((int) ids[2], (int) ids[3])));
        review("pageSize", "2", "page", "3").andExpect(jsonPath("$.items[*].scrapedItemId")
                .value(contains((int) ids[4])));
        review("pageSize", "2", "page", "4").andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.totalCount").value(5));
    }

    @Test
    void minConfidenceFiltersOnTheBestCandidateAndKeepsTheOthers() throws Exception {
        long exact = data.item("Genau 0,9").insert();
        data.candidate(exact, "a", "0.9", 1).insert();
        data.candidate(exact, "b", "0.6", 2).insert();
        long below = data.item("Knapp darunter").insert();
        data.candidate(below, "c", "0.8999", 1).insert();

        review("minConfidence", "0.9").andExpect(jsonPath("$.totalCount").value(1))
                .andExpect(jsonPath("$.items[0].scrapedItemId").value(exact))
                .andExpect(jsonPath("$.items[0].candidates[*].offCode").value(contains("a", "b")));
        review("minConfidence", "0").andExpect(jsonPath("$.totalCount").value(2));
        review("minConfidence", "0.95").andExpect(jsonPath("$.totalCount").value(0));
        // ?minConfidence= wie in der Spezifikation heißt "kein Filter".
        review("minConfidence", "").andExpect(jsonPath("$.totalCount").value(2));
    }

    @Test
    void categoryFilterIsExactAndEmptyMeansNoFilter() throws Exception {
        long milk = data.item("Milch").category("Milch").insert();
        data.candidate(milk, "a", "0.8", 1).insert();
        long bread = data.item("Brot").category("Brot").insert();
        data.candidate(bread, "b", "0.7", 1).insert();
        long none = data.item("Ohne Kategorie").insert();
        data.candidate(none, "c", "0.6", 1).insert();

        review("category", "Milch").andExpect(jsonPath("$.items[*].scrapedItemId").value(contains((int) milk)));
        review("category", "milch").andExpect(jsonPath("$.totalCount").value(0));
        review("category", "").andExpect(jsonPath("$.totalCount").value(3));
        review().andExpect(jsonPath("$.totalCount").value(3));
        review("category", "Milch", "minConfidence", "0.9").andExpect(jsonPath("$.totalCount").value(0));
    }

    @Test
    void blocksWithManualCandidateComeFirst() throws Exception {
        long scored = data.item("Mit Score").insert();
        data.candidate(scored, "a", "0.95", 1).insert();
        long linked = data.item("Von Hand verknüpft").insert();
        data.candidate(linked, "b", "0.7", 1).insert();
        data.candidate(linked, "manuell", "0", 0).manual().insert();
        // So sieht eine Zeile aus „Ohne Treffer“ aus, nachdem jemand eine URL eingefügt hat.
        long onlyManual = data.item("Nur von Hand").searchState("NO_MATCH").insert();
        data.candidate(onlyManual, "nur-manuell", "0", 0).manual().insert();

        // Erst Blöcke mit einem von Hand verknüpften Kandidaten, untereinander nach Konfidenz, eine Zeile ganz ohne
        // Konfidenz am Ende. Im Block steht der von Hand verknüpfte vorn.
        review().andExpect(jsonPath("$.items[*].scrapedItemId")
                        .value(contains((int) linked, (int) onlyManual, (int) scored)))
                .andExpect(jsonPath("$.items[0].candidates[*].offCode").value(contains("manuell", "b")))
                .andExpect(jsonPath("$.items[0].candidates[0].confidence").value(nullValue()));
        // Ohne Konfidenz fällt ein Block aus jedem Konfidenz-Filter.
        review("minConfidence", "0").andExpect(jsonPath("$.items[*].scrapedItemId")
                .value(contains((int) linked, (int) scored)));
    }

    @Test
    void resolvedAndNotFoodRowsAreNoReviewWork() throws Exception {
        long open = data.item("Offen").category("Milch").insert();
        data.candidate(open, "a", "0.8", 1).insert();
        long resolved = data.item("Schon Produkt").category("Milch").searchState("RESOLVED").insert();
        data.candidate(resolved, "b", "0.9", 1).insert();
        long notFood = data.item("Waschmittel").category("Waschmittel").searchState("NOT_FOOD").insert();
        data.candidate(notFood, "c", "0.9", 1).insert();

        review().andExpect(jsonPath("$.items[*].scrapedItemId").value(contains((int) open)));
        mockMvc.perform(get("/api/v1/admin/review/categories").header(AdminKeyFilter.HEADER, ReviewTestData.KEY))
                .andExpect(content().json("""
                        [{"category":"Milch","count":1}]""", JsonCompareMode.STRICT));
    }

    @Test
    void invalidParametersAre400() throws Exception {
        review("minConfidence", "1.01").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.minConfidence").value("muss zwischen 0 und 1 liegen"));
        review("minConfidence", "-0.1").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.minConfidence").exists());
        review("minConfidence", "abc").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.minConfidence").value("Ungültiger Wert."));
        review("page", "0").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.page").exists());
        review("pageSize", "101").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.pageSize").exists());
        review("pageSize", "100").andExpect(status().isOk());
    }

    @Test
    void categoriesCountOpenRowsWithoutFilters() throws Exception {
        for (String category : new String[] {"Milch", "Brot", "Milch", null}) {
            long item = data.item("Zeile").category(category).insert();
            data.candidate(item, "a", "0.6", 1).insert();
        }
        long decided = data.item("Entschieden").category("Obst").insert();
        data.candidate(decided, "b", "0.9", 1).decided("REJECTED").insert();
        data.item("Ohne Kandidaten").category("Gemüse").insert();

        mockMvc.perform(get("/api/v1/admin/review/categories").header(AdminKeyFilter.HEADER, ReviewTestData.KEY))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        [{"category":"Brot","count":1},{"category":"Milch","count":2}]""",
                        JsonCompareMode.STRICT));
    }

    @Test
    void categoriesOfAnEmptyQueueAreEmpty() throws Exception {
        mockMvc.perform(get("/api/v1/admin/review/categories").header(AdminKeyFilter.HEADER, ReviewTestData.KEY))
                .andExpect(status().isOk())
                .andExpect(content().json("[]", JsonCompareMode.STRICT));
    }

    private ResultActions review(String... params) throws Exception {
        var request = get("/api/v1/admin/review").header(AdminKeyFilter.HEADER, ReviewTestData.KEY);
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mockMvc.perform(request);
    }
}
