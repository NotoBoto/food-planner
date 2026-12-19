package de.foodplanner.application.port;

import java.math.BigDecimal;

import org.jspecify.annotations.Nullable;

/**
 * Filter der Review-Liste (§5.3); {@code null} bedeutet „nicht gesetzt".
 *
 * @param category      exakte Kategorie der gescrapten Zeile
 * @param minConfidence Mindestkonfidenz des besten offenen Kandidaten einer Zeile (einschließlich). Ein Block, der den
 *                      Filter erfüllt, zeigt alle seine offenen Kandidaten, auch schwächere.
 */
public record ReviewFilter(@Nullable String category, @Nullable BigDecimal minConfidence) {
}
