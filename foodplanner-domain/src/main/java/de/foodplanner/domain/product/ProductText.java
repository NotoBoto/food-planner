package de.foodplanner.domain.product;

import java.util.Locale;

/** Vereinheitlicht Texte von der Aldi-Seite, bevor {@link Unit} und {@link PackageSize} sie auswerten. */
final class ProductText {

    /** Geschütztes Leerzeichen, wie es Aldi in Preis- und Mengenangaben verwendet. */
    private static final char NBSP = 0x00A0;

    private ProductText() {
    }

    /** Geschützte Leerzeichen werden zu normalen; sonst bleibt der Text unverändert. */
    static String plainSpaces(String text) {
        return text.replace(NBSP, ' ');
    }

    /** Kleinbuchstaben, Leerraum zu einem Leerzeichen zusammengefasst; {@code null} wird zu {@code ""}. */
    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return plainSpaces(text).strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
