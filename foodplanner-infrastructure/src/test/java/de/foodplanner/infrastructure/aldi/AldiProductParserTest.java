package de.foodplanner.infrastructure.aldi;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.Set;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

import de.foodplanner.domain.RawProduct;
import de.foodplanner.domain.ScrapedRowValidator;
import de.foodplanner.domain.product.Unit;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class AldiProductParserTest {

    private static final String PRODUCT_URL =
            "https://www.aldi-sued.de/produkt/choceur-riesen-schokokuesse-300-g-000000000000153034";

    private final AldiProductParser parser = new AldiProductParser();

    private static String fixture(String name) throws IOException {
        return AldiFixtureSupport.load(AldiProductParserTest.class, name);
    }

    private RawProduct parse(String file) throws IOException {
        return parser.parse(fixture(file), "https://fallback").orElseThrow();
    }

    private static JsonNode productData(String html) throws IOException {
        String payload = Jsoup.parse(html).selectFirst("script#__NUXT_DATA__").data();
        return new NuxtPayloadResolver(JsonMapper.builder().build().readTree(payload))
                .resolveProduct()
                .orElseThrow()
                .node();
    }

    @Test
    void readsAllFieldsFromSavedPage() throws Exception {
        RawProduct product = parse("choceur-riesen-schokokuesse-300-g-000000000000153034.html");

        assertThat(product.name()).isEqualTo("CHOCEUR Riesen Schokoküsse 300 g");
        assertThat(product.priceCents()).isEqualTo(249L);
        assertThat(product.url()).isEqualTo(PRODUCT_URL);
        assertThat(product.categoryPath()).isNotEmpty();
        assertThat(product.imageUrl()).startsWith("https://");
        assertThat(product.aldiSku()).isEqualTo("000000000000153034");
    }

    @Test
    void takesExactMacrosNotSubItems() throws Exception {
        var nutrition = parse("choceur-riesen-schokokuesse-300-g-000000000000153034.html").nutrition();

        assertThat(nutrition).isNotNull();
        assertThat(nutrition.kcal()).isEqualByComparingTo("372");
        assertThat(nutrition.fat()).isEqualByComparingTo("9.8");
        assertThat(nutrition.carbs()).isEqualByComparingTo("68");
        assertThat(nutrition.protein()).isEqualByComparingTo("3.1");
    }

    @Test
    void readsMacrosByLabelWhenRowsInRealFixtureAreReordered() throws Exception {
        String html = fixture("choceur-riesen-schokokuesse-300-g-000000000000153034.html");
        RawProduct original = parser.parse(html, "x").orElseThrow();
        // Keine der 265 vollständigen Tabellen im Live-Lauf war anders sortiert; die gespeicherte Seite wird hier
        // gezielt im Arbeitsspeicher verändert (§9.3).
        String reordered = AldiFixtureSupport.mutateNuxt(html, graph -> graph.swapNutrientRows("Fett", "Eiweiß"));
        RawProduct product = parser.parse(reordered, "x").orElseThrow();

        assertThat(product.nutrition()).isEqualTo(original.nutrition());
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
    void per100mlBasisAndLitrePricePairGiveMl() throws Exception {
        RawProduct product = parse("my-vay-bio-haferdrink-natur-1-l-000000000000480580.html");

        assertThat(product.unit()).isEqualTo(Unit.ML);
        assertThat(product.nutrition()).isNotNull();
        assertThat(product.packageGrams()).isEqualTo(1000);
    }

    @Test
    void litrePricePairGivesMlWithoutNutritionTable() throws Exception {
        RawProduct product = parse("rheingau-riesling-qba-0-75-l-000000000000154622.html");

        assertThat(product.nutrition()).isNull();
        assertThat(product.unit()).isEqualTo(Unit.ML);
        assertThat(product.packageGrams()).isEqualTo(750);
    }

    @Test
    void contentUnitIsPreferredToComparisonDisplayForKnownUnits() throws Exception {
        String html = fixture("rheingau-riesling-qba-0-75-l-000000000000154622.html");
        String changed = AldiFixtureSupport.mutateNuxt(html, graph -> {
            graph.setText(graph.price(), "comparisonDisplay", "9,32 €/1 kg");
        });

        RawProduct product = parser.parse(changed, "x").orElseThrow();

        assertThat(product.unit()).isEqualTo(Unit.ML);
        assertThat(product.packageGrams()).isEqualTo(750);
    }

    @Test
    void fallsBackToComparisonDisplayForUnknownContentUnit() throws Exception {
        String html = fixture("choceur-riesen-schokokuesse-300-g-000000000000153034.html");
        String changed = AldiFixtureSupport.mutateNuxt(html, graph -> {
            graph.setText(graph.product(), "contentUnit", "sht");
            graph.setSellingSize("2 kg");
        });

        RawProduct product = parser.parse(changed, "x").orElseThrow();

        assertThat(product.unit()).isEqualTo(Unit.G);
        assertThat(product.packageGrams()).isEqualTo(300);
    }

    @Test
    void per100gWithoutPricePairGetsGramsFromProductName() throws Exception {
        String html = fixture("choceur-riesen-schokokuesse-300-g-000000000000153034.html");
        String changed = AldiFixtureSupport.mutateNuxt(html, graph -> {
            graph.setNull(graph.price(), "comparison");
            graph.setNull(graph.price(), "comparisonDisplay");
            graph.setNull(graph.product(), "sellingSize");
        });

        RawProduct product = parser.parse(changed, "x").orElseThrow();

        assertThat(product.unit()).isEqualTo(Unit.G);
        assertThat(product.packageGrams()).isEqualTo(300);
    }

    @Test
    void sellingSizeSuppliesVolumeUnitDespiteNutritionBasisPer100g() throws Exception {
        String html = fixture("choceur-riesen-schokokuesse-300-g-000000000000153034.html");
        String changed = AldiFixtureSupport.mutateNuxt(html, graph -> {
            graph.setNull(graph.price(), "comparison");
            graph.setNull(graph.price(), "comparisonDisplay");
            graph.setNull(graph.product(), "contentUnit");
            graph.setSellingSize("1 l");
        });

        RawProduct product = parser.parse(changed, "x").orElseThrow();

        assertThat(product.nutritionBasis()).isEqualTo("pro 100 g");
        assertThat(product.packageGrams()).isEqualTo(1000);
        assertThat(product.unit()).isEqualTo(Unit.ML);
    }

    @Test
    void sellingSizeIsUsedWhenPricePairIsMissing() throws Exception {
        String html = fixture("weihenstephan-h-milch-3-5-1-l-000000000000203338.html");
        String changed = AldiFixtureSupport.mutateNuxt(html, graph -> {
            graph.setNull(graph.price(), "comparison");
            graph.setNull(graph.price(), "comparisonDisplay");
            graph.setSellingSize("2 l");
        });

        RawProduct product = parser.parse(changed, "x").orElseThrow();

        assertThat(product.packageGrams()).isEqualTo(2000); // sellingSize hat Vorrang vor „1 l“ im Namen.
        assertThat(product.unit()).isEqualTo(Unit.ML);
    }

    @Test
    void noSizeAnywhereLeavesPackageGramsEmpty() throws Exception {
        RawProduct product = parse("meine-backwelt-vanillestange-000000000000187170.html");

        assertThat(product.packageGrams()).isNull();
        assertThat(product.unit()).isEqualTo(Unit.G);
    }

    @Test
    void pricePairUsesAmountWithoutBottleDeposit() throws Exception {
        String html = fixture("silverstone-genuine-rum-0-7-l-000000000000153150.html");
        String changed = AldiFixtureSupport.mutateNuxt(html,
                graph -> graph.setInteger(graph.price(), "amountRelevant", 724));
        RawProduct product = parser.parse(changed, "x").orElseThrow();
        JsonNode price = productData(changed).path("price");

        assertThat(price.path("bottleDeposit").asInt()).isGreaterThan(0);
        assertThat(price.path("amount").asInt()).isEqualTo(699);
        assertThat(price.path("amountRelevant").asInt()).isEqualTo(724);
        assertThat(price.path("comparison").asInt()).isEqualTo(999);
        assertThat(product.packageGrams()).isEqualTo(700);
        assertThat(product.unit()).isEqualTo(Unit.ML);
    }

    @Test
    void pricePairFallsBackToAmountRelevantWhenAmountIsMissing() throws Exception {
        String html = fixture("silverstone-genuine-rum-0-7-l-000000000000153150.html");
        String changed = AldiFixtureSupport.mutateNuxt(html, graph -> {
            graph.setNull(graph.price(), "amount");
            graph.setInteger(graph.price(), "amountRelevant", 724);
        });

        RawProduct product = parser.parse(changed, "x").orElseThrow();

        assertThat(product.packageGrams()).isEqualTo(725);
    }

    @Test
    void portionBasisBeforeMlBasisStillGivesMl() throws Exception {
        String html = fixture("my-vay-bio-haferdrink-natur-1-l-000000000000480580.html");
        String changed = AldiFixtureSupport.mutateNuxt(html, AldiFixtureSupport.NuxtGraph::addPortionBasisBeforeExisting);

        RawProduct product = parser.parse(changed, "x").orElseThrow();

        assertThat(product.unit()).isEqualTo(Unit.ML);
        assertThat(product.nutrition()).isNotNull();
        assertThat(product.nutritionBasis()).isEqualTo("pro 100 ml");
    }

    @Test
    void rejectedBasisIsStillPassedOnToValidatedRow() throws Exception {
        RawProduct product = parse("rio-d-oro-apfelsaft-1-l-000000000000205628.html");

        assertThat(product.nutrition()).isNull();
        assertThat(product.nutritionBasis()).isEqualTo("pro 1 ml");
        assertThat(product.unit()).isEqualTo(Unit.ML);

        var row = new ScrapedRowValidator(Set.of()).validate(product).orElseThrow();
        assertThat(row.nutritionBasis()).isEqualTo("pro 1 ml");
    }

    @Test
    void pageWithoutProductGivesEmpty() {
        assertThat(parser.parse("<html></html>", "x")).isEmpty();
    }

    @Test
    void fallsBackToProductNameWhenNuxtDataIsMissing() throws Exception {
        var document = Jsoup.parse(fixture("choceur-riesen-schokokuesse-300-g-000000000000153034.html"));
        document.select("script#__NUXT_DATA__").remove();

        RawProduct product = parser.parse(document.html(), "x").orElseThrow();

        assertThat(product.packageGrams()).isEqualTo(300);
        assertThat(product.unit()).isEqualTo(Unit.G);
    }

    @Test
    void endToEndWithValidatorMarksNotFood() throws Exception {
        RawProduct product = parse("choceur-riesen-schokokuesse-300-g-000000000000153034.html");

        var food = new ScrapedRowValidator(Set.of("Haushalt")).validate(product).orElseThrow();
        assertThat(product.categoryPath()).isNotEmpty();
        String category = product.categoryPath().get(product.categoryPath().size() - 1);
        var nonFood = new ScrapedRowValidator(Set.of(category)).validate(product).orElseThrow();

        assertThat(food.notFood()).isFalse();
        assertThat(food.nutrition()).isNotNull();
        assertThat(nonFood.notFood()).isTrue();
    }
}
