package de.foodplanner.infrastructure.seed;

import java.math.BigDecimal;
import java.util.List;

/** Ein Produkt im Seed. Nährwerte als {@link BigDecimal} wie in §4.4, alle vier oder keiner. */
public record SeedProduct(
        String productKey,
        String aldiSku,        // kann fehlen → null
        String offCode,
        String name,
        String brand,
        String category,
        Integer packageGrams,
        String unit,
        BigDecimal kcal100g,   // darf null sein
        BigDecimal protein100g,
        BigDecimal fat100g,
        BigDecimal carbs100g,
        String source,
        String aldiUrl,
        List<SeedPrice> prices) {}
