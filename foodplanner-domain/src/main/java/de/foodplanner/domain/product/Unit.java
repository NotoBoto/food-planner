package de.foodplanner.domain.product;

import java.util.Locale;
import java.util.regex.Pattern;


public enum Unit {
    G,
    ML;

    /** {@code pro 100 ml}; auch andere ml-Basen wie {@code pro 1 ml} kennzeichnen ein Volumenprodukt. */
    private static final Pattern ML_BASIS = Pattern.compile("pro \\d+ ml");

    private static final String LITRE_COMPARISON = "1 l";

    /** Geschütztes Leerzeichen, wie es Aldi in Preisangaben verwendet. */
    static final char NBSP = 0x00A0;

    /**
     * {@code ML}, wenn die Nährwertbasis in Millilitern angegeben ist oder die Vergleichseinheit des Preises
     * {@code /1 l} ist, sonst {@code G}. Beide Angaben dürfen fehlen.
     *
     * @param nutritionBasis Nährwertbasis wie {@code pro 100 ml}, oder {@code null}
     * @param comparisonUnit Vergleichseinheit des Preispaars ohne Schrägstrich wie {@code 1 l}, oder {@code null}
     */
    public static Unit of(String nutritionBasis, String comparisonUnit) {
        if (ML_BASIS.matcher(normalize(nutritionBasis)).matches()) {
            return ML;
        }
        if (normalize(comparisonUnit).equals(LITRE_COMPARISON)) {
            return ML;
        }
        return G;
    }

    /** Kleinbuchstaben, Leerraum (auch geschützte Leerzeichen) zu einem Leerzeichen zusammengefasst. */
    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.replace(NBSP, ' ').strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
