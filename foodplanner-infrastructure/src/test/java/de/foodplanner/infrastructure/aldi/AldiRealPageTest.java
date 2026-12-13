package de.foodplanner.infrastructure.aldi;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.stream.Stream;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import de.foodplanner.domain.Per100g;
import de.foodplanner.domain.RawProduct;
import de.foodplanner.domain.ScrapedRow;
import de.foodplanner.domain.ScrapedRowValidator;
import de.foodplanner.domain.product.Unit;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Prüft den Parser auf unveränderten Aldi-Seiten aus dem ersten Live-Lauf (§9.3). Die Erwartungswerte wurden aus den
 * gespeicherten Seiten und dem Snapshot abgelesen, nicht aus einem Parser-Lauf übernommen.
 */
class AldiRealPageTest {

    private static final String DIR = "/fixtures/aldi/";
    private static final ScrapedRowValidator VALIDATOR = new ScrapedRowValidator(Set.of("Haushaltsartikel"));

    record Expected(String file, String name, long priceCents, String sku, Per100g nutrition, String nutritionBasis,
            Integer packageGrams, Unit unit, boolean notFood) {
        @Override
        public String toString() {
            return file;
        }
    }

    private static Per100g n(String kcal, String protein, String fat, String carbs) {
        return new Per100g(new BigDecimal(kcal), new BigDecimal(protein), new BigDecimal(fat), new BigDecimal(carbs));
    }

    static Stream<Expected> pages() {
        return Stream.of(
                new Expected("choceur-riesen-schokokuesse-300-g-000000000000153034.html",
                        "CHOCEUR Riesen Schokoküsse 300 g", 249L, "000000000000153034",
                        n("372", "3.1", "9.8", "68"), "pro 100 g", 300, Unit.G, false),
                new Expected("clarke-s-kentucky-bourbon-whiskey-0-7-l-000000000000153078.html",
                        "CLARKE'S Kentucky Bourbon Whiskey 0,7 l", 899L, "000000000000153078",
                        n("221", "0.05", "0.05", "0.1"), "pro 100 ml", 700, Unit.ML, false),
                new Expected("ferrero-duplo-327-6-g-000000000000153018.html",
                        "FERRERO Duplo 327,6 g", 379L, "000000000000153018",
                        n("555", "6.1", "33.5", "56"), "pro 100 g", 328, Unit.G, false),
                new Expected("almare-raeucherlachs-200-g-000000000000107223.html",
                        "ALMARE Räucherlachs 200 g", 429L, "000000000000107223",
                        n("210", "20", "14", "0"), "pro 100 g", 200, Unit.G, false),
                new Expected("silverstone-genuine-rum-0-7-l-000000000000153150.html",
                        "SILVERSTONE Genuine Rum 0,7 l", 699L, "000000000000153150",
                        n("221", "0", "0", "0"), "pro 100 g", 700, Unit.ML, false),
                new Expected("bitburger-pils-premium-pils-0-5-l-000000000000182390.html",
                        "BITBURGER PILS Premium Pils 0,5 l", 99L, "000000000000182390",
                        n("40", "0", "0", "3.1"), "pro 100 ml", 500, Unit.ML, false),
                new Expected("frueh-koelsch-0-5-l-000000000000182536.html",
                        "FRÜH Kölsch 0,5 l", 109L, "000000000000182536", null, "pro 100 L", 500, Unit.ML, false),
                new Expected("goldaehren-kleiner-sandwichtoast-saaten-375-g-000000000000186872.html",
                        "GOLDÄHREN Kleiner Sandwichtoast Saaten 375 g", 99L, "000000000000186872",
                        null, null, 375, Unit.G, false),
                new Expected("meine-backwelt-vanillestange-000000000000187170.html",
                        "MEINE BACKWELT Vanillestange", 69L, "000000000000187170", null, null, null, Unit.G, false),
                new Expected("weihenstephan-h-milch-3-5-1-l-000000000000203338.html",
                        "WEIHENSTEPHAN H-Milch 3,5 % 1 l", 159L, "000000000000203338",
                        n("64", "3.5", "3.5", "4.7"), "pro 100 ml", 1000, Unit.ML, false),
                new Expected("rio-d-oro-apfelsaft-1-l-000000000000205628.html",
                        "RIO D' ORO Apfelsaft 1 l", 129L, "000000000000205628", null, "pro 1 ml", 1000, Unit.ML,
                        false),
                new Expected("my-vay-bio-haferdrink-natur-1-l-000000000000480580.html",
                        "MY VAY Bio-Haferdrink Natur 1 l", 90L, "000000000000480580",
                        n("40", "0.6", "1.4", "6"), "pro 100 ml", 1000, Unit.ML, false),
                new Expected("tandil-colorwaschmittel-2-025-kg-000000000000504879.html",
                        "TANDIL Colorwaschmittel 2,025 kg", 469L, "000000000000504879",
                        null, null, 2022, Unit.G, true), // Preispaar ergibt 2 022 g; sellingSize nennt 2 025 g.
                new Expected("rheingau-riesling-qba-0-75-l-000000000000154622.html",
                        "ALDI SÜD Rheingau Riesling QbA 0,75 l", 699L, "000000000000154622",
                        null, null, 750, Unit.ML, false));
    }

    private static String load(String file) throws IOException {
        try (InputStream in = AldiRealPageTest.class.getResourceAsStream(DIR + file)) {
            assertThat(in).as("Fixture %s fehlt", file).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static RawProduct parse(String file) throws IOException {
        return new AldiProductParser().parse(load(file), "https://www.aldi-sued.de/").orElseThrow();
    }

    private static JsonNode nuxtProduct(String file) throws IOException {
        String html = load(file);
        String payload = Jsoup.parse(html).selectFirst("script#__NUXT_DATA__").data();
        JsonNode graph = JsonMapper.builder().build().readTree(payload);
        return new NuxtPayloadResolver(graph).resolveProduct().orElseThrow().node();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("pages")
    void parsesRealSavedPage(Expected expected) throws Exception {
        RawProduct product = parse(expected.file());

        assertThat(product.name()).isEqualTo(expected.name());
        assertThat(product.priceCents()).isEqualTo(expected.priceCents());
        assertThat(product.aldiSku()).isEqualTo(expected.sku());
        assertThat(product.url()).startsWith("https://www.aldi-sued.de/produkt/");
        assertThat(product.imageUrl()).startsWith("https://");
        assertThat(product.categoryPath()).isNotEmpty();
        assertThat(product.packageGrams()).isEqualTo(expected.packageGrams());
        assertThat(product.unit()).isEqualTo(expected.unit());
        assertThat(product.nutritionBasis()).isEqualTo(expected.nutritionBasis());

        if (expected.nutrition() == null) {
            assertThat(product.nutrition()).isNull();
        } else {
            assertThat(product.nutrition()).isNotNull();
            assertThat(product.nutrition().kcal()).isEqualByComparingTo(expected.nutrition().kcal());
            assertThat(product.nutrition().protein()).isEqualByComparingTo(expected.nutrition().protein());
            assertThat(product.nutrition().fat()).isEqualByComparingTo(expected.nutrition().fat());
            assertThat(product.nutrition().carbs()).isEqualByComparingTo(expected.nutrition().carbs());
        }

        ScrapedRow row = VALIDATOR.validate(product).orElseThrow();
        assertThat(row.notFood()).as("NOT_FOOD").isEqualTo(expected.notFood());
        assertThat(row.packageGrams()).isEqualTo(expected.packageGrams());
        assertThat(row.unit()).isEqualTo(expected.unit());
        assertThat(row.nutritionBasis()).isEqualTo(expected.nutritionBasis());
    }

    @Test
    void pricePairUsesAmountWithoutBottleDeposit() throws Exception {
        String file = "silverstone-genuine-rum-0-7-l-000000000000153150.html";
        RawProduct product = parse(file);
        JsonNode price = nuxtProduct(file).path("price");

        assertThat(product.unit()).isEqualTo(Unit.ML);
        assertThat(product.packageGrams()).isEqualTo(700);
        assertThat(price.path("bottleDeposit").asInt()).isGreaterThan(0);
        assertThat(price.path("amount").asInt()).isEqualTo(699);
        assertThat(price.path("comparison").asInt()).isEqualTo(999);
    }
}
