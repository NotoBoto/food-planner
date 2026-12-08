package de.foodplanner.domain.product;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Tatsächliche Einheit eines Produkts (§4.2, §6.1). Dient nur der Anzeige und geht nie in eine Rechnung ein (§4.4):
 * Milliliter werden überall als Gramm behandelt.
 */
public enum Unit {
    G,
    ML;

    /**
     * Eine Mengenangabe in Millilitern irgendwo in der Basis: {@code pro 100 ml}, {@code pro 100ml}, {@code pro 1 ml},
     * {@code pro Portion (250 ml)}.
     */
    private static final Pattern ML_AMOUNT = Pattern.compile("\\d\\s*ml(?![\\p{L}])");

    private static final String LITRE_COMPARISON = "1 l";

    /**
     * {@code ML}, wenn irgendeine Nährwertbasis eine Angabe in Millilitern enthält oder die Vergleichseinheit des
     * Preises {@code /1 l} ist, sonst {@code G}.
     *
     * @param nutritionBases alle Nährwertbasen der Seite, darf leer sein oder {@code null} enthalten
     * @param comparisonUnit Vergleichseinheit des Preispaars ohne Schrägstrich wie {@code 1 l}, oder {@code null}
     */
    public static Unit of(List<String> nutritionBases, String comparisonUnit) {
        for (String basis : nutritionBases) {
            if (ML_AMOUNT.matcher(ProductText.normalize(basis)).find()) {
                return ML;
            }
        }
        if (ProductText.normalize(comparisonUnit).equals(LITRE_COMPARISON)) {
            return ML;
        }
        return G;
    }
}
