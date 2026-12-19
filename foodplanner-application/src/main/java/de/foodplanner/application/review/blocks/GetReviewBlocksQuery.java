package de.foodplanner.application.review.blocks;

import java.math.BigDecimal;

import org.jspecify.annotations.Nullable;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * Eingabe der Review-Liste (§5.3); die Grenzen gelten hier, nie im Controller (§3.2). {@code page} und
 * {@code pageSize} haben dieselben Grenzen wie in der Suche (§5.1).
 *
 * @param category      exakte Kategorie; {@code null} oder leer heißt „kein Filter"
 * @param minConfidence Mindestkonfidenz des besten offenen Kandidaten, 0…1
 * @param page          Seitennummer, ab 1
 * @param pageSize      Blöcke pro Seite
 */
public record GetReviewBlocksQuery(
        @Nullable String category,
        @DecimalMin(value = "0", message = "muss zwischen 0 und 1 liegen")
        @DecimalMax(value = "1", message = "muss zwischen 0 und 1 liegen") @Nullable BigDecimal minConfidence,
        @Min(value = 1, message = "muss zwischen 1 und 100000 liegen")
        @Max(value = 100000, message = "muss zwischen 1 und 100000 liegen") int page,
        @Min(value = 1, message = "muss zwischen 1 und 100 liegen")
        @Max(value = 100, message = "muss zwischen 1 und 100 liegen") int pageSize) {
}
