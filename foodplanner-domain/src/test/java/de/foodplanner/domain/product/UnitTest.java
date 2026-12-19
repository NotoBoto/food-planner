package de.foodplanner.domain.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class UnitTest {

    @ParameterizedTest(name = "{0} / {1} → {2}")
    @CsvSource(nullValues = "null", value = {
            "pro 100 ml,            null,  ML",
            "Pro 100 ML,            null,  ML",
            "pro 100ml,             null,  ML",
            "pro 1 ml,              null,  ML",
            "pro 100 ml (zubereitet), null, ML",
            "pro Portion (250 ml),  null,  ML",
            "null,                  1 l,   ML",
            "pro 100 g,             1 l,   ML",
            "pro 100 ml,            1 kg,  ML",
            "pro 100 g,             1 kg,  G",
            "pro 100 g,             null,  G",
            "null,                  1 kg,  G",
            "null,                  null,  G",
            "pro Portion,           null,  G",
            "pro 100 mlg,           null,  G"
    })
    void unitFromBasisAndComparison(String basis, String comparison, Unit expected) {
        assertThat(Unit.of(Arrays.asList(basis), comparison, null, null)).isEqualTo(expected);
    }

    @Test
    void anyBasisInMillilitresCounts() {
        // Portionsblock vor dem 100-ml-Block: die erste Basis allein ergäbe G
        assertThat(Unit.of(List.of("pro Portion", "pro 100 ml"), null, null, null)).isEqualTo(Unit.ML);
    }

    @Test
    void noBasesAndNoComparisonGiveGrams() {
        assertThat(Unit.of(List.of(), null, null, null)).isEqualTo(Unit.G);
    }

    @Test
    void volumeInSellingSizeOrNameSuppliesMissingUnit() {
        assertThat(Unit.of(List.of("pro 100 g"), null, "1 l", "Eisschale Vanille"))
                .isEqualTo(Unit.ML);
        assertThat(Unit.of(List.of("pro 100 g"), null, null, "Eisschale Vanille 1 l"))
                .isEqualTo(Unit.ML);
    }

    @Test
    void sellingSizeUnitWinsOverNameUnit() {
        assertThat(Unit.of(List.of(), null, "400 g", "Produkt 1 l")).isEqualTo(Unit.G);
    }
}
