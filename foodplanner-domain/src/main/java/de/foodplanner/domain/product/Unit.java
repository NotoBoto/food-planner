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
     * Preises {@code /1 l} ist. Eine Vergleichseinheit {@code /1 kg} ergibt {@code G}; sonst werden, wenn keine
     * Milliliter-Nährwertbasis oder Liter-Vergleichseinheit vorliegt, zuerst {@code sellingSize} und dann der
     * Produktname ausgewertet.
     *
     * @param nutritionBases alle Nährwertbasen der Seite, darf leer sein oder {@code null} enthalten
     * @param comparisonUnit Vergleichseinheit des Preispaars ohne Schrägstrich wie {@code 1 l}, oder {@code null}
     * @param sellingSize    {@code sellingSize} der Seite wie {@code 400 g}, oder {@code null}
     * @param name           Produktname, oder {@code null}
     */
    public static Unit of(List<String> nutritionBases, String comparisonUnit, String sellingSize, String name) {
        for (String basis : nutritionBases) {
            if (ML_AMOUNT.matcher(ProductText.normalize(basis)).find()) {
                return ML;
            }
        }
        String normalizedComparisonUnit = ProductText.normalize(comparisonUnit);
        if (normalizedComparisonUnit.equals(LITRE_COMPARISON)) {
            return ML;
        }
        if (normalizedComparisonUnit.equals("1 kg")) {
            return G;
        }
        Unit sizeUnit = PackageSize.unitFromText(sellingSize).orElse(null);
        if (sizeUnit != null) {
            return sizeUnit;
        }
        sizeUnit = PackageSize.unitFromText(name).orElse(null);
        if (sizeUnit != null) {
            return sizeUnit;
        }
        return G;
    }
}
