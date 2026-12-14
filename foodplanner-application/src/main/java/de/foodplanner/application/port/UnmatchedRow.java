package de.foodplanner.application.port;

/**
 * Eine gescrapte Zeile ohne Treffer bei Open Food Facts (§5.3, §5.4).
 *
 * @param sourceUrl Aldi-Seite, von der die Zeile stammt
 */
public record UnmatchedRow(long scrapedItemId, String rawName, long priceCents, String sourceUrl) {
}
