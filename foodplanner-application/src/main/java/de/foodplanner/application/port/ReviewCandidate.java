package de.foodplanner.application.port;

import java.math.BigDecimal;

import org.jspecify.annotations.Nullable;

/**
 * Ein offener Kandidat aus Open Food Facts zu einer gescrapten Zeile (§5.4). Nährwerte pro 100 g, bei einer Zeile mit
 * {@code unit = ML} pro 100 ml, auf eine Nachkommastelle gerundet.
 *
 * @param name                        Produktname bei Open Food Facts; dort nicht immer gesetzt
 * @param packageGrams                Packungsgröße aus Open Food Facts, sonst die aus dem Aldi-Namen; {@code null},
 *                                    wenn keine von beiden bekannt ist
 * @param packageGramsFromScrapedName {@code true}, wenn {@code packageGrams} aus dem Aldi-Namen stammt
 * @param confidence                  0…1; {@code null} bei einem von Hand verknüpften Kandidaten
 * @param offUrl                      Produktseite bei Open Food Facts
 */
public record ReviewCandidate(
        long id,
        String offCode,
        @Nullable String name,
        @Nullable String brand,
        @Nullable Integer packageGrams,
        boolean packageGramsFromScrapedName,
        @Nullable BigDecimal confidence,
        String offUrl,
        @Nullable BigDecimal protein100g,
        @Nullable BigDecimal fat100g,
        @Nullable BigDecimal carbs100g,
        @Nullable BigDecimal kcal100g,
        @Nullable String imageUrl) {
}
