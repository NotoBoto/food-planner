package de.foodplanner.application.review.unmatched;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * Eingabe der Liste „Ohne Treffer" (§5.3), mit denselben Grenzen wie die Suche (§5.1).
 *
 * @param page     Seitennummer, ab 1
 * @param pageSize Zeilen pro Seite
 */
public record GetUnmatchedRowsQuery(
        @Min(value = 1, message = "muss zwischen 1 und 100000 liegen")
        @Max(value = 100000, message = "muss zwischen 1 und 100000 liegen") int page,
        @Min(value = 1, message = "muss zwischen 1 und 100 liegen")
        @Max(value = 100, message = "muss zwischen 1 und 100 liegen") int pageSize) {
}
