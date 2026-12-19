package de.foodplanner.application.port;

/**
 * Anzahl der Review-Blöcke einer Kategorie (§5.3).
 *
 * @param count Zeilen mit offenen Kandidaten in dieser Kategorie
 */
public record CategoryCount(String category, long count) {
}
