package de.foodplanner.domain;

/**
 * Bearbeitungsstand einer gescrapten Zeile (§4.2).
 *
 * <p>{@code RESOLVED}: Aus der Zeile ist bereits ein Katalogprodukt entstanden, sie ist keine Review-Arbeit.
 * {@code NOT_FOOD}: Die Zeile liegt in einer konfigurierten Non-Food-Kategorie und wird nie gesucht.
 */
public enum SearchState {
    NOT_SEARCHED,
    SEARCHED,
    NO_MATCH,
    RESOLVED,
    NOT_FOOD
}
