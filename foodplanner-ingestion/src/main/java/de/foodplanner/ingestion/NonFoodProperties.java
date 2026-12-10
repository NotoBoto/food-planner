package de.foodplanner.ingestion;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code ingestion.non-food-categories}: Kategorien, deren Zeilen als {@code NOT_FOOD} gespeichert und nie gesucht
 * werden (§6.1). Verglichen wird mit jeder Stufe des Kategoriepfads, ohne Groß- und Kleinschreibung. Ohne Einstellung
 * wird nichts markiert.
 */
@ConfigurationProperties(prefix = "ingestion")
public record NonFoodProperties(List<String> nonFoodCategories) {

    public NonFoodProperties {
        nonFoodCategories = nonFoodCategories == null ? List.of()
                : nonFoodCategories.stream().filter(category -> !category.isBlank()).toList();
    }
}
