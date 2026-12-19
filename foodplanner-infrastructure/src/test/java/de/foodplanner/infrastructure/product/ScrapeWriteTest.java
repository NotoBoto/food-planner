package de.foodplanner.infrastructure.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

import de.foodplanner.application.ScrapedPageRepository;
import de.foodplanner.application.port.ProductRepository;
import de.foodplanner.application.port.ReviewRepository;
import de.foodplanner.application.scrape.write.WriteOutcome;
import de.foodplanner.application.scrape.write.WriteScrapedRowCommand;
import de.foodplanner.application.scrape.write.WriteScrapedRowHandler;
import de.foodplanner.domain.Per100g;
import de.foodplanner.domain.ScrapedRow;
import de.foodplanner.domain.SearchState;
import de.foodplanner.domain.product.Unit;
import de.foodplanner.infrastructure.InfrastructureTestApplication;
import de.foodplanner.infrastructure.JdbcScrapedPageRepository;
import de.foodplanner.infrastructure.PostgresTestConfiguration;
import de.foodplanner.infrastructure.review.JdbcReviewRepository;

/**
 * Die Verzweigung beim Schreiben eines Scrapes gegen PostgreSQL (§4.3, §4.4, §6.1): alle drei Wege, Preisablösung mit
 * Historie und „null löscht nichts" für {@code refreshScrapedFields}.
 */
@SpringBootTest(classes = InfrastructureTestApplication.class)
@Import({PostgresTestConfiguration.class, JdbcProductRepository.class, JdbcReviewRepository.class,
        JdbcScrapedPageRepository.class})
@Transactional
class ScrapeWriteTest {

    private static final Instant T1 = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-12-02T10:00:00Z");
    private static final Instant T3 = Instant.parse("2026-12-03T10:00:00Z");
    private static final URI PAGE = URI.create("https://www.aldi-sued.de/produkt/milch-1000");
    private static final Per100g MILK = new Per100g(new BigDecimal("64"), new BigDecimal("3.4"),
            new BigDecimal("3.5"), new BigDecimal("4.8"));

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ScrapedPageRepository pages;

    @Autowired
    ProductRepository products;

    @Autowired
    ReviewRepository review;

    WriteScrapedRowHandler handler;

    @BeforeEach
    void setUp() {
        handler = new WriteScrapedRowHandler(pages, products, review);
    }

    // ---------------------------------------------------------------- Weg: Seite beschreibt das Produkt

    @Test
    void completeRowCreatesAnAldiProductWithPriceResolvesTheRowAndBindsThePage() {
        WriteOutcome outcome = write(PAGE, complete(PAGE, 119), T1);

        assertThat(outcome).isEqualTo(WriteOutcome.ALDI_PRODUCT);
        Map<String, Object> product = jdbc.sql("SELECT * FROM product").query().singleRow();
        assertThat(product).containsEntry("aldi_sku", "1000").containsEntry("source", "ALDI")
                .containsEntry("name", "Milch 1 l").containsEntry("package_grams", 1000)
                .containsEntry("unit", "ML").containsEntry("category", "Milch");
        assertThat((BigDecimal) product.get("protein100")).isEqualByComparingTo("3.4");
        long productId = (Long) product.get("id");
        assertThat(prices(productId)).containsExactly(new PriceRow(119, true));
        assertThat(pages.boundProductId(PAGE)).contains(productId);
        assertThat(searchState(PAGE)).isEqualTo("RESOLVED");
    }

    @Test
    void anExistingSkuIsFoundInsteadOfCreatedAgain() {
        URI otherPage = URI.create("https://www.aldi-sued.de/produkt/milch-1000-b");
        write(PAGE, complete(PAGE, 119), T1);

        write(otherPage, complete(otherPage, 119), T2);

        assertThat(count("product")).isOne();
        long productId = jdbc.sql("SELECT id FROM product").query(Long.class).single();
        assertThat(pages.boundProductId(otherPage)).contains(productId);
    }

    @Test
    void aRowWithoutPackageSizeCreatesNoProductAndIsQueued() {
        ScrapedRow row = row(PAGE, 119, "1000", MILK, null, false);

        assertThat(write(PAGE, row, T1)).isEqualTo(WriteOutcome.QUEUED);

        assertThat(count("product")).isZero();
        assertThat(count("price")).isZero();
        assertThat(searchState(PAGE)).isEqualTo("NOT_SEARCHED");
        assertThat(pages.boundProductId(PAGE)).isEmpty();
    }

    @Test
    void aRowWithoutUnitCreatesNoProductAndIsQueued() {
        ScrapedRow row = new ScrapedRow("Milch 1 l", 119, PAGE.toString(), "Milch", null, "1000", MILK, "pro 100 ml",
                1000, null, false);

        assertThat(write(PAGE, row, T1)).isEqualTo(WriteOutcome.QUEUED);

        assertThat(count("product")).isZero();
        assertThat(searchState(PAGE)).isEqualTo("NOT_SEARCHED");
    }

    // ---------------------------------------------------------------- Weg: Review

    @Test
    void rowsWithoutNutritionOrSkuAreQueuedForSearch() {
        URI noSku = URI.create("https://www.aldi-sued.de/produkt/ohne-sku");
        write(PAGE, row(PAGE, 119, "1000", null, 1000, false), T1);
        write(noSku, row(noSku, 119, null, MILK, 1000, false), T1);

        assertThat(searchState(PAGE)).isEqualTo("NOT_SEARCHED");
        assertThat(searchState(noSku)).isEqualTo("NOT_SEARCHED");
        assertThat(count("product")).isZero();
    }

    @Test
    void nonFoodRowsAreStoredAsNotFoodEvenWithCompleteData() {
        assertThat(write(PAGE, row(PAGE, 119, "1000", MILK, 1000, true), T1)).isEqualTo(WriteOutcome.NOT_FOOD);

        assertThat(searchState(PAGE)).isEqualTo("NOT_FOOD");
        assertThat(count("product")).isZero();
    }

    @Test
    void scrapingTheSameUnresolvedPageAgainKeepsOneRowAndCountsItAsRefreshed() {
        assertThat(write(PAGE, row(PAGE, 119, "1000", null, null, false), T1)).isEqualTo(WriteOutcome.QUEUED);
        assertThat(write(PAGE, row(PAGE, 129, "1000", null, null, false), T2)).isEqualTo(WriteOutcome.REFRESHED);

        assertThat(count("scraped_item")).isOne();
    }

    @Test
    void aQueuedRowBecomesNotFoodOnceItsCategoryIsConfigured() {
        write(PAGE, row(PAGE, 119, "1000", null, null, false), T1);

        assertThat(write(PAGE, row(PAGE, 119, "1000", null, null, true), T2)).isEqualTo(WriteOutcome.NOT_FOOD);

        assertThat(searchState(PAGE)).isEqualTo("NOT_FOOD");
        assertThat(count("scraped_item")).isOne();
    }

    @Test
    void anAlreadySearchedRowBecomesNotFoodToo() {
        write(PAGE, row(PAGE, 119, "1000", null, null, false), T1);
        jdbc.sql("UPDATE scraped_item SET search_state = 'NO_MATCH'").update();

        assertThat(write(PAGE, row(PAGE, 119, "1000", null, null, true), T2)).isEqualTo(WriteOutcome.NOT_FOOD);

        assertThat(searchState(PAGE)).isEqualTo("NOT_FOOD");
    }

    @Test
    void aResolvedRowStaysResolvedEvenInANonFoodCategory() {
        write(PAGE, complete(PAGE, 119), T1);
        // Eine andere, noch ungebundene Seite liefert dieselbe Zeile, jetzt in einer Non-Food-Kategorie.
        URI otherPage = URI.create("https://www.aldi-sued.de/produkt/milch-1000-b");

        assertThat(write(otherPage, row(PAGE, 119, "1000", MILK, 1000, true), T2))
                .isEqualTo(WriteOutcome.REFRESHED);

        assertThat(searchState(PAGE)).isEqualTo("RESOLVED");
    }

    // ---------------------------------------------------------------- Weg: gebundene Seite

    @Test
    void aBoundPageRecordsANewPriceAndQueuesNothing() {
        write(PAGE, complete(PAGE, 119), T1);
        long productId = jdbc.sql("SELECT id FROM product").query(Long.class).single();
        long itemsBefore = count("scraped_item");

        // Die Seite liefert diesmal keine Nährwerte: Der Weg hängt nur an der Bindung.
        WriteOutcome outcome = write(PAGE, row(PAGE, 129, null, null, null, false), T2);

        assertThat(outcome).isEqualTo(WriteOutcome.PRICE_FOR_BOUND_PRODUCT);
        assertThat(prices(productId)).containsExactly(new PriceRow(129, true), new PriceRow(119, false));
        assertThat(count("scraped_item")).isEqualTo(itemsBefore);
        assertThat(count("product")).isOne();
    }

    // ---------------------------------------------------------------- Preisablösung

    @Test
    void aChangedPriceSupersedesTheOldOneAndKeepsTheHistory() {
        write(PAGE, complete(PAGE, 119), T1);
        write(PAGE, complete(PAGE, 129), T2);
        write(PAGE, complete(PAGE, 109), T3);

        long productId = jdbc.sql("SELECT id FROM product").query(Long.class).single();
        assertThat(prices(productId)).containsExactly(
                new PriceRow(109, true), new PriceRow(129, false), new PriceRow(119, false));
    }

    @Test
    void anUnchangedPriceInsertsNothingAndOnlyAdvancesScrapedAt() {
        write(PAGE, complete(PAGE, 119), T1);
        write(PAGE, complete(PAGE, 119), T2);

        assertThat(count("price")).isOne();
        assertThat(jdbc.sql("SELECT scraped_at FROM price WHERE is_current").query(OffsetDateTime.class).single()
                .toInstant()).isEqualTo(T2);
    }

    @Test
    void anOlderScrapeDoesNotRewriteTheHistory() {
        write(PAGE, complete(PAGE, 119), T2);
        write(PAGE, complete(PAGE, 99), T1);

        long productId = jdbc.sql("SELECT id FROM product").query(Long.class).single();
        assertThat(prices(productId)).containsExactly(new PriceRow(119, true));
        assertThat(jdbc.sql("SELECT scraped_at FROM price").query(OffsetDateTime.class).single().toInstant())
                .isEqualTo(T2);
    }

    @Test
    void pricesAreStoredAsWholeCents() {
        write(PAGE, complete(PAGE, 119), T1);

        assertThat(jdbc.sql("SELECT pg_typeof(price_cents)::text FROM price").query(String.class).single())
                .isEqualTo("bigint");
    }

    // ---------------------------------------------------------------- refreshScrapedFields

    @Test
    void refreshNeverOverwritesAStoredValueWithNull() {
        ScrapedRow full = row(PAGE, 119, "1000", MILK, 1000, false);
        long id = review.enqueue(full, SearchState.NOT_SEARCHED, T1);

        review.refreshScrapedFields(id, new ScrapedRow("Milch 1 l", 119, PAGE.toString(), null, null, null, null,
                null, null, null, false));

        Map<String, Object> item = item(id);
        assertThat(item).containsEntry("category", "Milch").containsEntry("image_url", "https://img/milch.jpg")
                .containsEntry("aldi_sku", "1000").containsEntry("package_grams", 1000).containsEntry("unit", "ML")
                .containsEntry("nutrition_basis", "pro 100 ml");
        assertThat((BigDecimal) item.get("kcal100")).isEqualByComparingTo("64");
        assertThat((BigDecimal) item.get("carbs100")).isEqualByComparingTo("4.8");
    }

    @Test
    void refreshWritesNewValues() {
        long id = review.enqueue(row(PAGE, 119, null, null, null, false),
                SearchState.NOT_SEARCHED, T1);

        review.refreshScrapedFields(id, new ScrapedRow("Vollmilch 1 l", 119, PAGE.toString(), "Frischmilch",
                "https://img/neu.jpg", "1000", MILK, "pro 100 ml", 1030, Unit.ML, false));

        Map<String, Object> item = item(id);
        assertThat(item).containsEntry("raw_name", "Vollmilch 1 l").containsEntry("category", "Frischmilch")
                .containsEntry("image_url", "https://img/neu.jpg").containsEntry("aldi_sku", "1000")
                .containsEntry("package_grams", 1030).containsEntry("unit", "ML");
        assertThat((BigDecimal) item.get("protein100")).isEqualByComparingTo("3.4");
    }

    @Test
    void refreshNeverTouchesSearchStatePriceOrScrapedAt() {
        long id = review.enqueue(row(PAGE, 119, null, null, null, false),
                SearchState.NOT_SEARCHED, T1);
        jdbc.sql("UPDATE scraped_item SET search_state = 'SEARCHED' WHERE id = :id").param("id", id).update();

        review.refreshScrapedFields(id, row(PAGE, 999, "1000", MILK, 1000, false));

        Map<String, Object> item = item(id);
        assertThat(item).containsEntry("search_state", "SEARCHED").containsEntry("price_cents", 119L);
        assertThat(((Timestamp) item.get("scraped_at")).toInstant()).isEqualTo(T1);
    }

    @Test
    void writingARowThatWasAlreadySearchedKeepsItsState() {
        write(PAGE, row(PAGE, 119, null, null, null, false), T1);
        jdbc.sql("UPDATE scraped_item SET search_state = 'SEARCHED'").update();

        write(PAGE, row(PAGE, 129, null, null, null, false), T2);

        assertThat(searchState(PAGE)).isEqualTo("SEARCHED");
    }

    // ---------------------------------------------------------------- Hilfen

    private WriteOutcome write(URI page, ScrapedRow row, Instant scrapedAt) {
        return handler.handle(new WriteScrapedRowCommand(page, row, scrapedAt));
    }

    /** Vollständige Milch: vier Makros, Artikelnummer 1000, 1000 g. */
    private static ScrapedRow complete(URI page, long priceCents) {
        return row(page, priceCents, "1000", MILK, 1000, false);
    }

    private static ScrapedRow row(URI page, long priceCents, String sku, Per100g nutrition, Integer packageGrams,
            boolean notFood) {
        return new ScrapedRow("Milch 1 l", priceCents, page.toString(), "Milch", "https://img/milch.jpg", sku,
                nutrition, "pro 100 ml", packageGrams, Unit.ML, notFood);
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }

    private String searchState(URI page) {
        return jdbc.sql("SELECT search_state FROM scraped_item WHERE url = :url")
                .param("url", page.toString()).query(String.class).single();
    }

    private Map<String, Object> item(long id) {
        return jdbc.sql("SELECT * FROM scraped_item WHERE id = :id").param("id", id).query().singleRow();
    }

    /** Neueste zuerst. */
    private List<PriceRow> prices(long productId) {
        return jdbc.sql("SELECT price_cents, is_current FROM price WHERE product_id = :id ORDER BY scraped_at DESC, id DESC")
                .param("id", productId)
                .query((rs, rowNum) -> new PriceRow(rs.getLong("price_cents"), rs.getBoolean("is_current")))
                .list();
    }

    private record PriceRow(long priceCents, boolean current) {
    }
}
