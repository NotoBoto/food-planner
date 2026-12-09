package de.foodplanner.infrastructure.aldi;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.jsoup.Jsoup;

import de.foodplanner.domain.RawProduct;
import de.foodplanner.domain.product.Unit;

class AldiProductParserTest {

    private static final String PRODUCT_URL =
            "https://www.aldi-sued.de/produkt/choceur-riesen-schokokuesse-300-g-000000000000153034";

    private final AldiProductParser parser = new AldiProductParser();

    private static String fixture(String name) throws IOException {
        try (var in = AldiProductParserTest.class.getResourceAsStream("/fixtures/aldi/" + name)) {
            assertThat(in).as("Fixture %s fehlt", name).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void readsAllFieldsFromSavedPage() throws Exception {
        RawProduct product = parser.parse(
                fixture("choceur-riesen-schokokuesse-300-g-000000000000153034.html"),
                "https://fallback").orElseThrow();

        assertThat(product.name()).isEqualTo("CHOCEUR Riesen Schokoküsse 300 g");
        assertThat(product.priceCents()).isEqualTo(249L);
        assertThat(product.url()).isEqualTo(PRODUCT_URL);
        assertThat(product.categoryPath()).isNotEmpty();
        assertThat(product.imageUrl()).startsWith("https://");
        assertThat(product.aldiSku()).isEqualTo("000000000000153034");
    }

    @Test
    void takesExactMacrosNotSubItems() throws Exception {
        var nutrition = parser.parse(
                fixture("choceur-riesen-schokokuesse-300-g-000000000000153034.html"), "x")
                .orElseThrow().nutrition();

        assertThat(nutrition).isNotNull();
        assertThat(nutrition.kcal()).isEqualByComparingTo("372");
        assertThat(nutrition.fat()).isEqualByComparingTo("9.8");
        assertThat(nutrition.carbs()).isEqualByComparingTo("68");
        assertThat(nutrition.protein()).isEqualByComparingTo("3.1");
    }

    @Test
    void realPageWithProteinLastStillReadsAllMacros() throws Exception {
        String html = fixture("choceur-riesen-schokokuesse-300-g-000000000000153034.html");
        RawProduct product = parser.parse(html, "x").orElseThrow();
        String table = html.substring(html.indexOf("\"nutritionalValues\""));

        assertThat(product.nutrition()).isNotNull();
        assertThat(product.nutrition().protein()).isEqualByComparingTo("3.1");
        assertThat(product.nutrition().fat()).isEqualByComparingTo("9.8");
        assertThat(table.indexOf("\"Energie [kcal]\"")).isLessThan(table.indexOf("\"Fett\""));
        assertThat(table.indexOf("\"Fett\"")).isLessThan(table.indexOf("\"Kohlenhydrate\""));
        assertThat(table.indexOf("\"Kohlenhydrate\"")).isLessThan(table.indexOf("\"Eiweiß\""));
    }

    @Test
    void missingMacroMeansNoNutritionAtAll() throws Exception {
        String html = fixture("choceur-riesen-schokokuesse-300-g-000000000000153034.html")
                .replace("Eiweiß", "Eiweiss");

        assertThat(parser.parse(html, "x").orElseThrow().nutrition()).isNull();
    }

    @Test
    void wrongBasisMeansNoNutrition() throws Exception {
        String html = fixture("choceur-riesen-schokokuesse-300-g-000000000000153034.html")
                .replace("pro 100 g", "pro Portion");

        assertThat(parser.parse(html, "x").orElseThrow().nutrition()).isNull();
    }

    @Test
    void unparsableValueMeansNoNutrition() throws Exception {
        String html = fixture("choceur-riesen-schokokuesse-300-g-000000000000153034.html")
                .replace("9,8 g", "9,8abc");

        assertThat(parser.parse(html, "x").orElseThrow().nutrition()).isNull();
    }

    @Test
    void pageWithoutProductGivesEmpty() {
        assertThat(parser.parse("<html></html>", "x")).isEmpty();
    }

    @Test
    void fallsBackToProductNameWhenNuxtDataIsMissing() throws Exception {
        var document = Jsoup.parse(
                fixture("choceur-riesen-schokokuesse-300-g-000000000000153034.html"));
        document.select("script#__NUXT_DATA__").remove();

        RawProduct product = parser.parse(document.html(), "x").orElseThrow();

        assertThat(product.packageGrams()).isEqualTo(300);
        assertThat(product.unit()).isEqualTo(Unit.G);
    }

}
