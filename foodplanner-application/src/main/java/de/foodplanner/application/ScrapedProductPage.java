package de.foodplanner.application;

import java.net.URI;
import java.time.Instant;

import de.foodplanner.domain.RawProduct;

/**
 * Eine ausgelesene Produktseite, noch unvalidiert.
 *
 * @param pageUrl   URL der abgerufenen Seite, wie in der Sitemap; daran hängt die Bindung an ein Produkt (§6.1)
 * @param product   was der Parser aus der Seite gelesen hat
 * @param fetchedAt Zeitpunkt des Abrufs, gilt als {@code scrapedAt}
 */
public record ScrapedProductPage(URI pageUrl, RawProduct product, Instant fetchedAt) {
}
