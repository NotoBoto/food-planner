package de.foodplanner.infrastructure.seed;

import java.util.List;

public record SeedProduct(
        String productKey,
        String aldiSku,        // kann fehlen → null
        String offCode,
        String name,
        String brand,
        String category,
        Integer packageGrams,
        String unit,
        Double kcal100g,       // Double statt double: darf null sein
        Double protein100g,
        Double fat100g,
        Double carbs100g,
        String source,
        String aldiUrl,
        List<SeedPrice> prices) {}
