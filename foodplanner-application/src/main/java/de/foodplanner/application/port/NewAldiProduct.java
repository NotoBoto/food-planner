package de.foodplanner.application.port;

import org.jspecify.annotations.Nullable;

import de.foodplanner.domain.Per100g;
import de.foodplanner.domain.product.Unit;

/**
 * Ein Produkt, das eine Aldi-Seite vollständig beschreibt (§4.3, Weg 1): Artikelnummer, Packungsgröße und alle vier
 * Makronährstoffe stammen von derselben Seite.
 *
 * @param packageGrams Packungsgröße in ganzen Gramm; ohne sie entsteht kein Produkt (§4.4)
 */
public record NewAldiProduct(
        String aldiSku,
        String name,
        @Nullable String category,
        int packageGrams,
        Unit unit,
        Per100g nutrition) {
}
