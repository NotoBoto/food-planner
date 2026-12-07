package de.foodplanner.domain;

import java.util.List;

import de.foodplanner.domain.product.Unit;

/**
 * @param nutritionBasis Nährwertbasis wie auf der Seite, z. B. {@code pro 100 ml}, auch bei verworfener Tabelle;
 *                       {@code null} ohne Angabe
 * @param packageGrams Packungsgröße in ganzen Gramm (ml als g), {@code null}, wenn keine Quelle eine plausible Größe
 *                     liefert (§6.1)
 * @param unit         tatsächliche Einheit, nur zur Anzeige (§4.4)
 */
public record RawProduct(
        String name,
        Long priceCents,
        String url,
        List<String> categoryPath,
        String imageUrl,
        String aldiSku,
        Per100g nutrition,
        String nutritionBasis,
        Integer packageGrams,
        Unit unit) {
}
