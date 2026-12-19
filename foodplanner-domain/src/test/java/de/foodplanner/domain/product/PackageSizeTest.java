package de.foodplanner.domain.product;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PackageSizeTest {

    // --- Preispaar ---

    @Test
    void pricePairPerKilo() {
        assertThat(PackageSize.fromPricePair(129L, 258L, "1 kg")).contains(500);
    }

    @Test
    void pricePairPerLitreCountsAsGrams() {
        assertThat(PackageSize.fromPricePair(119L, 119L, "1 l")).contains(1000);
    }

    @Test
    void pricePairRoundsHalfUpToWholeGrams() {
        // 199 / 498 × 1000 = 399,598… → 400
        assertThat(PackageSize.fromPricePair(199L, 498L, "1 kg")).contains(400);
        // 1 / 400 × 1000 = 2,5 → 3 (HALF_UP, nicht HALF_EVEN)
        assertThat(PackageSize.fromPricePair(1L, 400L, "1 kg")).contains(3);
    }

    @Test
    void pricePairToleratesCaseAndSpacing() {
        assertThat(PackageSize.fromPricePair(129L, 258L, " 1 KG ")).contains(500);
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "129, 258, 100 g",
            "129, 258, 1 Stück",
            "129, 258, null",
            "null, 258, 1 kg",
            "129, null, 1 kg",
            "129, 0, 1 kg",
            "0, 258, 1 kg"
    })
    void unusablePricePairGivesNothing(Long amount, Long comparison, String unit) {
        assertThat(PackageSize.fromPricePair(amount, comparison, unit)).isEmpty();
    }

    // --- Text (sellingSize und Name) ---

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "400 g                          | 400",
            "2,025 kg                       | 2025",
            "1 l                            | 1000",
            "1,5 l                          | 1500",
            "500 ml                         | 500",
            "1.000 g                        | 1000",
            "6 x 1,5 l                      | 9000",
            "4×125 g                        | 500",
            "Frische Vollmilch 3,5 % 1 l    | 1000",
            "Nuss-Nougat-Creme 400 g        | 400",
            "Butter 250g                    | 250",
            "Erdnüsse 200 g, gesalzen       | 200"
    })
    void readsSizeFromText(String text, int grams) {
        assertThat(PackageSize.fromText(text)).contains(grams);
    }

    @Test
    void lastSizeInTextWins() {
        // die erste Angabe ergäbe 150 g
        assertThat(PackageSize.fromText("Joghurt 150 g, 4 x 150 g")).contains(600);
        assertThat(PackageSize.fromText("Wiener Würstchen 4 x 100 g, 400 g")).contains(400);
    }

    @Test
    void extrasAfterPlusAreIgnored() {
        // die letzte Angabe wäre die Zugabe von 50 g
        assertThat(PackageSize.fromText("Kaffee 500 g + 50 g gratis")).contains(500);
        assertThat(PackageSize.fromText("Kaffee 500 g+50 g gratis")).contains(500);
        assertThat(PackageSize.fromText("Müsli + 20 % mehr")).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "null",
            "''",
            "Butter-Laugenecke",
            "Vollmilch 3,5 %",
            "Bio-Eier Gr. L",
            "Glasreiniger 1.5 l"
    })
    void textWithoutSizeGivesNothing(String text) {
        assertThat(PackageSize.fromText(text)).isEmpty();
    }

    // --- Reihenfolge der Quellen ---

    @Test
    void sellingSizeWithinRoundingOfPricePairWins() {
        // 4,69 € bei 2,32 €/kg ergibt 2 021,6 g; zulässig sind 2 017,2 … 2 025,9 g
        assertThat(PackageSize.resolve(469L, 232L, "1 kg", "2,025 kg", "Colorwaschmittel 3 kg")).contains(2025);
        assertThat(PackageSize.resolve(469L, 232L, "1 l", "2,025 l", null)).contains(2025);
    }

    @Test
    void sellingSizeExactlyOnUpperBoundWins() {
        // Brot: 1,39 € bei 3,48 €/kg ergibt 399,4 g; obere Grenze 139 000 / 347,5 = 400,0 g, eingeschlossen,
        // weil 347,5 Cent kaufmännisch zu 348 Cent gerundet werden
        assertThat(PackageSize.resolve(139L, 348L, "1 kg", "400 g", "Weizenmischbrot 500 g")).contains(400);
        // Essigessenz aus dem Snapshot: 0,59 € bei 1,48 €/kg, obere Grenze 59 000 / 147,5 = 400,0 g
        assertThat(PackageSize.resolve(59L, 148L, "1 kg", "400 g", null)).contains(400);
    }

    @Test
    void sellingSizeExactlyOnLowerBoundLosesToPricePair() {
        // 1,39 € bei 3,47 €/kg ergibt 400,6 g → 401; untere Grenze 139 000 / 347,5 = 400,0 g, ausgeschlossen,
        // weil 347,5 Cent kaufmännisch zu 348 Cent gerundet würden, nicht zu 347
        assertThat(PackageSize.resolve(139L, 347L, "1 kg", "400 g", null)).contains(401);
        // knapp darüber liegt sie im Intervall
        assertThat(PackageSize.resolve(139L, 347L, "1 kg", "400,1 g", null)).contains(400);
    }

    @Test
    void sellingSizeWithDecimalsWithinRoundingIsRoundedHalfUp() {
        // 1,99 € bei 9,41 €/kg ergibt 211,5 g → 211; zulässig sind 211,4 … 211,6 g, sellingSize 211,5 g → 212
        assertThat(PackageSize.resolve(199L, 941L, "1 kg", "211,5 g", null)).contains(212);
    }

    @Test
    void sellingSizeOutsideRoundingFallsBackToPricePair() {
        assertThat(PackageSize.resolve(139L, 348L, "1 kg", "401 g", "Weizenmischbrot 400 g")).contains(399);
        assertThat(PackageSize.resolve(469L, 232L, "1 kg", "2,5 kg", "Colorwaschmittel 2,025 kg")).contains(2022);
    }

    @Test
    void pricePairWithoutSellingSizeIsUnchanged() {
        assertThat(PackageSize.resolve(139L, 348L, "1 kg", null, "Weizenmischbrot 400 g")).contains(399);
        assertThat(PackageSize.resolve(139L, 348L, "1 kg", "Packung", null)).contains(399);
    }

    @Test
    void sellingSizeWinsOverNameWithoutPricePair() {
        assertThat(PackageSize.resolve(null, null, null, "400 g", "Creme 500 g")).contains(400);
    }

    @Test
    void nameIsLastResort() {
        assertThat(PackageSize.resolve(95L, null, null, null, "Frische Vollmilch 3,5 % 1 l")).contains(1000);
    }

    @Test
    void noSourceGivesEmpty() {
        assertThat(PackageSize.resolve(79L, null, null, null, "Butter-Laugenecke")).isEmpty();
    }

    // --- Grenzen 1 g und 50 000 g ---

    @Test
    void boundsAreInclusive() {
        assertThat(PackageSize.fromText("1 g")).contains(1);
        assertThat(PackageSize.fromText("50 kg")).contains(50_000);
        assertThat(PackageSize.fromText("50.000 g")).contains(50_000);
    }

    @Test
    void outOfBoundsIsDiscarded() {
        assertThat(PackageSize.fromText("0,4 g")).isEmpty();
        assertThat(PackageSize.fromText("50.001 g")).isEmpty();
        assertThat(PackageSize.fromText("0 g")).isEmpty();
        // Grenzen gelten vor der Rundung: 0,5 g wird nicht zu 1 g, 50 000,4 g nicht zu 50 000 g
        assertThat(PackageSize.fromText("0,5 g")).isEmpty();
        assertThat(PackageSize.fromText("50.000,4 g")).isEmpty();
        assertThat(PackageSize.fromText("1,4 g")).contains(1);
        assertThat(PackageSize.fromText("1,5 g")).contains(2);
        // 1 / 1000 × 1000 = 1 g ist gültig, 1 / 2001 × 1000 = 0,4998 → 0 g nicht
        assertThat(PackageSize.fromPricePair(1L, 1000L, "1 kg")).contains(1);
        assertThat(PackageSize.fromPricePair(1L, 2001L, "1 kg")).isEmpty();
        // 50 001 g aus dem Preispaar
        assertThat(PackageSize.fromPricePair(50_001L, 1000L, "1 kg")).isEmpty();
    }

    @Test
    void implausiblePricePairFallsBackToSellingSize() {
        // Vergleichspreis offensichtlich falsch: 199 / 1 × 1000 = 199 000 g
        assertThat(PackageSize.resolve(199L, 1L, "1 kg", "400 g", "Creme 500 g")).contains(400);
    }

    @Test
    void implausibleSellingSizeFallsBackToName() {
        assertThat(PackageSize.resolve(null, null, null, "0,2 g", "Creme 500 g")).contains(500);
        assertThat(PackageSize.resolve(null, null, null, "60 kg", "Creme 500 g")).contains(500);
    }

    @Test
    void implausibleEverywhereGivesEmpty() {
        assertThat(PackageSize.resolve(199L, 1L, "1 kg", "60 kg", "Sack 0,5 g")).isEmpty();
    }
}
