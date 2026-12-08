package de.foodplanner.infrastructure.aldi;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.foodplanner.domain.RawProduct;
import de.foodplanner.domain.ScrapedRowValidator;
import de.foodplanner.domain.product.Unit;

class AldiProductParserTest {

    private static final String PRODUCT_URL =
            "https://www.aldi-sued.de/produkt/nusskati-nuss-nougat-creme-400-g-000000000000549987";

    private final AldiProductParser parser = new AldiProductParser();

    private static String fixture(String name) throws IOException {
        try (var in = AldiProductParserTest.class.getResourceAsStream("/fixtures/" + name)) {
            assertThat(in).as("Fixture %s fehlt", name).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void readsAllFieldsFromSavedPage() throws Exception {
        RawProduct product = parser.parse(fixture("aldi_product.html"), "https://fallback").orElseThrow();

        assertThat(product.name()).isEqualTo("NUSSKATI Nuss-Nougat-Creme 400 g");
        assertThat(product.priceCents()).isEqualTo(199L);
        assertThat(product.url()).isEqualTo(PRODUCT_URL);
        assertThat(product.categoryPath()).isEqualTo(List.of("Startseite", "Produkte", "Fairtrade-Produkte"));
        assertThat(product.imageUrl()).contains("NussNougatCreme");
        assertThat(product.aldiSku()).isEqualTo("000000000000549987");
    }

    @Test
    void takesExactMacrosNotSubItems() throws Exception {
        var nutrition = parser.parse(fixture("aldi_product.html"), "x").orElseThrow().nutrition();

        assertThat(nutrition).isNotNull();
        assertThat(nutrition.kcal()).isEqualByComparingTo("553");
        assertThat(nutrition.fat()).isEqualByComparingTo("34.9");
        assertThat(nutrition.carbs()).isEqualByComparingTo("51.2");
        assertThat(nutrition.protein()).isEqualByComparingTo("6.5");
    }

    @Test
    void reversedRowOrderGivesSameResult() throws Exception {
        var normal = parser.parse(fixture("aldi_product.html"), "x").orElseThrow();
        var reversed = parser.parse(fixture("aldi_product_reversed.html"), "x").orElseThrow();

        assertThat(reversed.nutrition()).isEqualTo(normal.nutrition());
    }

    @Test
    void missingMacroMeansNoNutritionAtAll() throws Exception {
        String html = fixture("aldi_product.html").replace("Eiweiß", "Eiweiss");

        assertThat(parser.parse(html, "x").orElseThrow().nutrition()).isNull();
    }

    @Test
    void wrongBasisMeansNoNutrition() throws Exception {
        String html = fixture("aldi_product.html").replace("pro 100 g", "pro Portion");

        assertThat(parser.parse(html, "x").orElseThrow().nutrition()).isNull();
    }

    @Test
    void unparsableValueMeansNoNutrition() throws Exception {
        String html = fixture("aldi_product.html").replace("34,9 g", "34,9abc");

        assertThat(parser.parse(html, "x").orElseThrow().nutrition()).isNull();
    }

    // --- Einheit und Packungsgröße (#10) ---

    @Test
    void per100mlBasisAndLitrePricePairGiveMl() throws Exception {
        RawProduct product = parser.parse(fixture("aldi_drink_100ml.html"), "x").orElseThrow();

        assertThat(product.unit()).isEqualTo(Unit.ML);
        assertThat(product.nutrition()).isNotNull();
        assertThat(product.packageGrams()).isEqualTo(1500); // 1,05 € bei 0,70 €/1 l
    }

    @Test
    void litrePricePairGivesMlWithoutNutritionTable() throws Exception {
        RawProduct product = parser.parse(fixture("aldi_juice_no_nutrition.html"), "x").orElseThrow();

        assertThat(product.nutrition()).isNull();
        assertThat(product.unit()).isEqualTo(Unit.ML);
        assertThat(product.packageGrams()).isEqualTo(1000); // nur das Preispaar kennt die Größe
    }

    @Test
    void per100gWithoutPricePairGivesGramsFromName() throws Exception {
        RawProduct product = parser.parse(fixture("aldi_product.html"), "x").orElseThrow();

        assertThat(product.unit()).isEqualTo(Unit.G);
        assertThat(product.packageGrams()).isEqualTo(400); // "Nuss-Nougat-Creme 400 g"
    }

    @Test
    void sellingSizeIsUsedWhenPricePairIsMissing() throws Exception {
        String html = fixture("aldi_drink_100ml.html")
                .replace("\"comparison\": 13, \"comparisonDisplay\": 14", "\"comparison\": null, \"comparisonDisplay\": null")
                .replace("\"1,5 l\", {\"amount\"", "\"2 l\", {\"amount\"");

        RawProduct product = parser.parse(html, "x").orElseThrow();

        assertThat(product.packageGrams()).isEqualTo(2000); // sellingSize "2 l" vor Name "1,5 l"
        assertThat(product.unit()).isEqualTo(Unit.ML); // Basis pro 100 ml reicht
    }

    @Test
    void noSizeAnywhereLeavesPackageGramsEmpty() throws Exception {
        String html = fixture("aldi_juice_no_nutrition.html")
                .replace("\"comparison\": 10, \"comparisonDisplay\": 12", "\"comparison\": null, \"comparisonDisplay\": null");

        RawProduct product = parser.parse(html, "x").orElseThrow();

        assertThat(product.packageGrams()).isNull();
        assertThat(product.unit()).isEqualTo(Unit.G);
    }

    @Test
    void pricePairUsesAmountWithoutDeposit() throws Exception {
        // amount 0,75 €, Pfand 0,25 €, amountRelevant 1,00 €, Grundpreis 0,50 €/1 l
        RawProduct product = parser.parse(fixture("aldi_drink_deposit.html"), "x").orElseThrow();

        assertThat(product.packageGrams()).isEqualTo(1500); // mit amountRelevant wären es 2000
        assertThat(product.unit()).isEqualTo(Unit.ML);
    }

    @Test
    void pricePairFallsBackToAmountRelevantWithoutAmount() throws Exception {
        String html = fixture("aldi_drink_deposit.html").replace("{\"amount\": 10, ", "{");

        RawProduct product = parser.parse(html, "x").orElseThrow();

        assertThat(product.packageGrams()).isEqualTo(2000); // 1,00 € bei 0,50 €/1 l
    }

    @Test
    void portionBlockBeforeMlBlockStillGivesMl() throws Exception {
        // vor den 100-ml-Block (Index 33) kommt ein Block "pro Portion" ohne Werte
        String html = fixture("aldi_drink_100ml.html")
                .replace("\"multiInformations\": 32}", "\"multiInformations\": 38}")
                .replace("\"comparison\": 13, \"comparisonDisplay\": 14", "\"comparison\": null, \"comparisonDisplay\": null")
                .replace("[19, 23, 27, 31]]", "[19, 23, 27, 31], \"pro Portion\", [], "
                        + "{\"nutritionalValueBasisDisplay\": 35, \"nutritionalValues\": 36}, [37, 33]]");

        RawProduct product = parser.parse(html, "x").orElseThrow();

        assertThat(product.unit()).isEqualTo(Unit.ML); // ohne Preispaar hängt ML allein an den Basen
        assertThat(product.nutrition()).isNotNull();
        assertThat(product.nutritionBasis()).isEqualTo("pro 100 ml"); // die Basis der genutzten Tabelle
    }

    @Test
    void rejectedBasisIsStillPassedOn() throws Exception {
        String html = fixture("aldi_drink_100ml.html").replace("\"pro 100 ml\"", "\"pro 1 ml\"");

        RawProduct product = parser.parse(html, "x").orElseThrow();

        assertThat(product.nutrition()).isNull();
        assertThat(product.nutritionBasis()).isEqualTo("pro 1 ml");
        assertThat(product.unit()).isEqualTo(Unit.ML);
    }

    @Test
    void pageWithoutProductGivesEmpty() {
        assertThat(parser.parse("<html></html>", "x")).isEmpty();
    }

    @Test
    void endToEndWithValidatorMarksNotFood() throws Exception {
        RawProduct product = parser.parse(fixture("aldi_product.html"), "x").orElseThrow();

        var food = new ScrapedRowValidator(Set.of("Haushalt")).validate(product).orElseThrow();
        var nonFood = new ScrapedRowValidator(Set.of("Fairtrade-Produkte")).validate(product).orElseThrow();

        assertThat(food.notFood()).isFalse();
        assertThat(food.nutrition()).isNotNull(); // 6,5 + 34,9 + 51,2 = 92,6 <= 105
        assertThat(nonFood.notFood()).isTrue();
    }
}
