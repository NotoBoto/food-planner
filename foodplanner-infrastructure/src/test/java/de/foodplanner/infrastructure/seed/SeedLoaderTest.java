package de.foodplanner.infrastructure.seed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import de.foodplanner.application.port.PriceHistoryEntry;
import de.foodplanner.application.port.ProductDetail;
import de.foodplanner.application.port.ProductRepository;
import de.foodplanner.infrastructure.InfrastructureTestApplication;
import de.foodplanner.infrastructure.PostgresTestConfiguration;

/**
 * {@link SeedLoader} gegen PostgreSQL (§6.4, §9.1). Bewusst ohne {@code @Transactional}: Der Loader öffnet seine eigene
 * Transaktion, und der Rollback-Test braucht eine echte Transaktionsgrenze. Deshalb werden die Tabellen vor und nach
 * jedem Test geleert, damit die übrigen Datenbanktests im geteilten Container einen leeren Katalog sehen.
 */
@SpringBootTest(classes = InfrastructureTestApplication.class)
@Import({PostgresTestConfiguration.class, SeedLoader.class, SeedLoaderTest.ProductRepositories.class})
class SeedLoaderTest {

    /**
     * Die JDBC-Repositories sind paketprivat; das Detail wird über den Port {@link ProductRepository} gelesen. Der
     * {@link TypeExcludeFilter} hält Testkonfigurationen anderer Tests im Paket (z. B. aus
     * {@code ScrapeWriteTransactionTest}) aus dem Scan heraus.
     */
    @TestConfiguration(proxyBeanMethods = false)
    @ComponentScan(basePackages = "de.foodplanner.infrastructure.product",
            excludeFilters = @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class))
    static class ProductRepositories {
    }

    private static final String MILK_KEY = "\"productKey\": \"aldi:4061458012345\"";

    @Autowired
    SeedLoader loader;

    @Autowired
    ProductRepository repository;

    @Autowired
    JdbcClient jdbc;

    @TempDir
    Path tempDir;

    @BeforeEach
    @AfterEach
    void clearCatalog() {
        jdbc.sql("TRUNCATE product, price, scraped_page RESTART IDENTITY CASCADE").update();
    }

    @Test
    void emptyCatalogIsFilledWithProductsPricesAndAldiPage() {
        loader.load(resource("seed/products.json"));

        assertThat(count("SELECT count(*) FROM product")).isEqualTo(3);
        assertThat(count("SELECT count(*) FROM price")).isEqualTo(4);
        assertThat(count("""
                SELECT count(*) FROM (SELECT product_id FROM price WHERE is_current
                GROUP BY product_id HAVING count(*) = 1) t""")).isEqualTo(3);
        assertThat(jdbc.sql("SELECT source FROM product ORDER BY id").query(String.class).list())
                .containsExactly("ALDI", "OPENFOODFACTS", "ALDI");
    }

    @Test
    void seededAldiProductHasDetailWithAldiUrlAndFullPriceHistory() {
        loader.load(resource("seed/products.json"));
        long id = jdbc.sql("SELECT id FROM product WHERE aldi_sku = '4061458012345'").query(Long.class).single();

        ProductDetail detail = repository.detail(id).orElseThrow();

        assertThat(detail.productKey()).isEqualTo("aldi:4061458012345");
        assertThat(detail.name()).isEqualTo("Fettarme Milch 1,5 %");
        assertThat(detail.brand()).isEqualTo("Milsani");
        assertThat(detail.category()).isEqualTo("Milchprodukte");
        assertThat(detail.packageGrams()).isEqualTo(1000);
        assertThat(detail.offCode()).isEqualTo("4061458012345");
        assertThat(detail.kcal100g()).isEqualByComparingTo("47");
        assertThat(detail.protein100g()).isEqualByComparingTo("3.4");
        assertThat(detail.fat100g()).isEqualByComparingTo("1.5");
        assertThat(detail.carbs100g()).isEqualByComparingTo("4.9");
        assertThat(detail.unit()).isEqualTo("ML");
        assertThat(detail.priceCents()).isEqualTo(105);
        assertThat(detail.aldiUrl()).isEqualTo("https://www.aldi-sued.de/de/p.fettarme-milch.4061458012345.html");
        assertThat(detail.priceHistory()).containsExactly(
                new PriceHistoryEntry(105, Instant.parse("2026-12-08T09:10:00Z"), true),
                new PriceHistoryEntry(99, Instant.parse("2026-11-20T09:12:00Z"), false));
        assertThat(jdbc.sql("SELECT fetched_at FROM scraped_page").query(Timestamp.class).single().toInstant())
                .isEqualTo(Instant.parse("2026-12-08T09:10:00Z"));
    }

    @Test
    void productWithoutNutrientsAndPriceSourcesAreStoredAsInSeed() {
        loader.load(resource("seed/products.json"));
        long waterId = jdbc.sql("SELECT id FROM product WHERE aldi_sku = '4061458099999'").query(Long.class).single();

        ProductDetail water = repository.detail(waterId).orElseThrow();

        assertThat(water.brand()).isNull();
        assertThat(water.packageGrams()).isEqualTo(1500);
        assertThat(water.kcal100g()).isNull();
        assertThat(water.protein100g()).isNull();
        assertThat(water.fat100g()).isNull();
        assertThat(water.carbs100g()).isNull();
        assertThat(jdbc.sql("SELECT source_name FROM price ORDER BY price_cents").query(String.class).list())
                .containsExactly("aldi-sued", "aldi-sued", "aldi-sued", "off");
    }

    @Test
    void secondRunWritesNothing() {
        loader.load(resource("seed/products.json"));
        List<Long> productIds = ids("product");
        List<Long> priceIds = ids("price");
        List<Long> pageIds = ids("scraped_page");

        loader.load(resource("seed/products.json"));

        assertThat(ids("product")).isEqualTo(productIds);
        assertThat(ids("price")).isEqualTo(priceIds);
        assertThat(ids("scraped_page")).isEqualTo(pageIds);
    }

    @Test
    void missingFileIsNoError() {
        assertThatCode(() -> loader.load(tempDir.resolve("gibt-es-nicht.json"))).doesNotThrowAnyException();
        assertThat(count("SELECT count(*) FROM product")).isZero();
    }

    @Test
    void unsupportedVersionAborts() throws IOException {
        Path file = Files.writeString(tempDir.resolve("seed.json"), "{\"version\":2,\"products\":[]}");

        assertThatThrownBy(() -> loader.load(file))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Seed-Version 2");
        assertThat(count("SELECT count(*) FROM product")).isZero();
    }

    @Test
    void brokenJsonAborts() throws IOException {
        Path file = Files.writeString(tempDir.resolve("seed.json"), "{\"version\":1,\"products\":[");

        assertThatThrownBy(() -> loader.load(file))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("nicht lesbar");
        assertThat(count("SELECT count(*) FROM product")).isZero();
    }

    @Test
    void unknownFieldAborts() throws IOException {
        Path file = seedWith(MILK_KEY, MILK_KEY + ", \"pakageGrams\": 1000");

        assertThatThrownBy(() -> loader.load(file))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("nicht lesbar");
        assertThat(count("SELECT count(*) FROM product")).isZero();
    }

    @Test
    void productKeyNotMatchingSkuAborts() throws IOException {
        Path file = seedWith("\"productKey\": \"aldi:4061458099999\"", "\"productKey\": \"aldi:falsch\"");

        assertThatThrownBy(() -> loader.load(file))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("aldi:falsch");
        assertThat(count("SELECT count(*) FROM product")).isZero();
    }

    @Test
    void unknownUnitAbortsWithProductKey() throws IOException {
        Path file = seedWith("\"unit\": \"G\"", "\"unit\": \"L\"");

        assertThatThrownBy(() -> loader.load(file))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("off:5000000000017");
        assertThat(count("SELECT count(*) FROM product")).isZero();
    }

    @Test
    void missingProductsAborts() throws IOException {
        Path file = Files.writeString(tempDir.resolve("seed.json"), "{\"version\":1}");

        assertThatThrownBy(() -> loader.load(file))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("products");
    }

    @Test
    void missingPricesAbortsWithProductKey() throws IOException {
        Path file = Files.writeString(tempDir.resolve("seed.json"), """
                {"version": 1, "products": [{"productKey": "off:5000000000017", "offCode": "5000000000017",
                 "name": "Haferflocken", "packageGrams": 500, "unit": "G", "source": "OPENFOODFACTS"}]}
                """);

        assertThatThrownBy(() -> loader.load(file))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("off:5000000000017");
        assertThat(count("SELECT count(*) FROM product")).isZero();
    }

    @Test
    void priceWithoutScrapedAtAbortsWithProductKey() throws IOException {
        Path file = seedWith("\"sourceName\": \"off\", \"scrapedAt\": \"2026-12-01T10:00:00Z\", ",
                "\"sourceName\": \"off\", ");

        assertThatThrownBy(() -> loader.load(file))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("off:5000000000017");
        assertThat(count("SELECT count(*) FROM product")).isZero();
    }

    /**
     * Das letzte Produkt hat dieselbe Artikelnummer wie das erste. Das findet erst der Unique-Index der Datenbank, die
     * ersten beiden Produkte sind dann schon geschrieben. Ohne die Transaktion im Loader bleiben sie stehen.
     */
    @Test
    void databaseErrorInLastProductRollsBackWholeSeed() throws IOException {
        String json = Files.readString(resource("seed/products.json"))
                .replace("\"productKey\": \"aldi:4061458099999\"", "\"productKey\": \"aldi:4061458012345\"")
                .replace("\"aldiSku\": \"4061458099999\"", "\"aldiSku\": \"4061458012345\"");
        Path file = Files.writeString(tempDir.resolve("seed.json"), json);

        assertThatThrownBy(() -> loader.load(file)).isInstanceOf(RuntimeException.class);
        assertThat(count("SELECT count(*) FROM product")).isZero();
        assertThat(count("SELECT count(*) FROM price")).isZero();
        assertThat(count("SELECT count(*) FROM scraped_page")).isZero();
    }

    private Path seedWith(String target, String replacement) throws IOException {
        String json = Files.readString(resource("seed/products.json"));
        assertThat(json).contains(target);
        return Files.writeString(tempDir.resolve("seed.json"), json.replace(target, replacement));
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    private List<Long> ids(String table) {
        return jdbc.sql("SELECT id FROM " + table + " ORDER BY id").query(Long.class).list();
    }

    private Path resource(String name) {
        try {
            return Path.of(Objects.requireNonNull(getClass().getResource("/" + name)).toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }
}
