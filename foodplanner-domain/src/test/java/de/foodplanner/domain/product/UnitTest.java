package de.foodplanner.domain.product;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class UnitTest {

    @ParameterizedTest(name = "{0} / {1} → {2}")
    @CsvSource(nullValues = "null", value = {
            "pro 100 ml,  null,  ML",
            "Pro 100 ML,  null,  ML",
            "pro 1 ml,    null,  ML",
            "null,        1 l,   ML",
            "pro 100 g,   1 l,   ML",
            "pro 100 ml,  1 kg,  ML",
            "pro 100 g,   1 kg,  G",
            "pro 100 g,   null,  G",
            "null,        1 kg,  G",
            "null,        null,  G",
            "pro Portion, null,  G"
    })
    void unitFromBasisAndComparison(String basis, String comparison, Unit expected) {
        assertThat(Unit.of(basis, comparison)).isEqualTo(expected);
    }
}
