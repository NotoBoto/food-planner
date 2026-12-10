package de.foodplanner.application.scrape.write;

import java.net.URI;
import java.time.Instant;

import de.foodplanner.domain.ScrapedRow;

/**
 * Eingabe für das Schreiben einer validierten Zeile.
 *
 * @param pageUrl   URL der abgerufenen Seite; an ihr hängt die Bindung an ein Produkt. Sie kann von
 *                  {@link ScrapedRow#url()} abweichen, die aus dem ld+json der Seite stammt.
 * @param row       die validierte Zeile
 * @param scrapedAt Zeitpunkt des Abrufs
 */
public record WriteScrapedRowCommand(URI pageUrl, ScrapedRow row, Instant scrapedAt) {
}
