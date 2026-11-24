package de.foodplanner.domain;

import de.foodplanner.domain.product.Unit;

/**
 * @param packageGrams Packungsgröße in ganzen Gramm, {@code null} ohne plausible Quelle; eine solche Zeile wird nie zu
 *                     einem Produkt (§4.4)
 * @param unit         tatsächliche Einheit, nur zur Anzeige
 */
public record ScrapedRow(
        String rawName,
        long priceCents,
        String url,
        String category,
        String imageUrl,
        String aldiSku,
        Per100g nutrition,
        Integer packageGrams,
        Unit unit,
        boolean notFood) {
}
