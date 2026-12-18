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
    private static final String KILO_COMPARISON = "1 kg";

    /**
     * Die Einheit, genaueste Quelle zuerst:
     * <ol>
     * <li>{@code ML}, wenn irgendeine Nährwertbasis eine Angabe in Millilitern enthält;</li>
     * <li>die Vergleichseinheit des Preises: {@code /1 l} → {@code ML}, {@code /1 kg} → {@code G};</li>
     * <li>die Einheit der Größe in {@code sellingSize}, dann im Namen: {@code ml}/{@code l} → {@code ML},
     * {@code g}/{@code kg} → {@code G};</li>
     * <li>sonst {@code G}.</li>
     * </ol>
     *
     * @param nutritionBases alle Nährwertbasen der Seite, darf leer sein oder {@code null} enthalten
     * @param comparisonUnit Vergleichseinheit des Preispaars ohne Schrägstrich wie {@code 1 l}, oder {@code null}
     * @param sellingSize    {@code sellingSize} der Seite wie {@code 400 g}, oder {@code null}
     * @param name           gescrapter Name, oder {@code null}
     */
    public static Unit of(List<String> nutritionBases, String comparisonUnit, String sellingSize, String name) {
        for (String basis : nutritionBases) {
            if (ML_AMOUNT.matcher(ProductText.normalize(basis)).find()) {
                return ML;
            }
        }
        String comparison = ProductText.normalize(comparisonUnit);
        if (comparison.equals(LITRE_COMPARISON)) {
            return ML;
        }
        if (comparison.equals(KILO_COMPARISON)) {
            return G;
        }
        return PackageSize.unitFromText(sellingSize)
                .or(() -> PackageSize.unitFromText(name))
                .orElse(G);
    }
}
