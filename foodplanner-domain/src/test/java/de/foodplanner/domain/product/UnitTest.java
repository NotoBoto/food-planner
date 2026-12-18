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

    @ParameterizedTest(name = "{0} / {1} / {2} / {3} → {4}")
    @CsvSource(nullValues = "null", value = {
            // ohne Preispaar und ohne ml-Basis: Größe in sellingSize, dann im Namen
            "null,       null,      null,     Eisschale Vanille 1 l,   ML",
            "pro 100 g,  null,      null,     Eisschale Vanille 1 l,   ML",
            "pro 100 g,  1 Stück,   null,     Eisschale Vanille 1 l,   ML",
            "null,       null,      500 ml,   Duschgel,                ML",
            "null,       null,      500 ml,   Duschgel 1 kg,           ML",
            "null,       null,      400 g,    Eisschale 1 l,           G",
            "null,       null,      Packung,  Eisschale Vanille 1 l,   ML",
            "null,       null,      null,     Butter-Laugenecke,       G",
            "null,       null,      60 l,     'Wasser 1,5 l',            ML",
            // die Vergleichseinheit legt die Einheit fest, die Größe zählt dann nicht
            "null,       1 kg,      400 ml,   Essigessenz 400 ml,      G",
            "null,       1 l,       400 g,    Sirup 400 g,             ML",
            // eine ml-Basis gilt vor allem anderen
            "pro 100 ml, 1 kg,      400 g,    Sirup 400 g,             ML"
    })
    void unitFromSizeWhenBasisAndComparisonDoNotDecide(String basis, String comparison, String sellingSize,
            String name, Unit expected) {
        assertThat(Unit.of(Arrays.asList(basis), comparison, sellingSize, name)).isEqualTo(expected);
    }

    @Test
    void noBasesAndNoComparisonGiveGrams() {
        assertThat(Unit.of(List.of(), null, null, null)).isEqualTo(Unit.G);
    }
}
