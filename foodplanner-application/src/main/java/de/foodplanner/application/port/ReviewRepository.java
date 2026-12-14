package de.foodplanner.application.port;

import java.time.Instant;
import java.util.Optional;

import de.foodplanner.domain.ScrapedRow;
import de.foodplanner.domain.SearchState;

/**
 * Gescrapte Zeilen und ihre Review-Arbeit (§4.2). Bisher nur der Teil, den das Schreiben eines Scrapes braucht (§6.1);
 * Kandidaten und Entscheidungen kommen mit {@code search-off} und der Freigabe.
 *
 * <p>Eine gescrapte Zeile ist über ihre URL identifiziert: Ein erneuter Scrape derselben Seite legt keine zweite Zeile
 * an, sondern frischt die vorhandene über {@link #refreshScrapedFields} auf.
 */
public interface ReviewRepository {

    /** @return die ID der gescrapten Zeile zu dieser URL, oder leer, wenn es noch keine gibt */
    Optional<Long> scrapedItemIdByUrl(String url);

    /**
     * Legt eine neue gescrapte Zeile an.
     *
     * @param state Anfangszustand, z. B. {@code NOT_SEARCHED}, {@code NOT_FOOD} oder {@code RESOLVED}
     * @return die ID der neuen Zeile
     */
    long enqueue(ScrapedRow row, SearchState state, Instant scrapedAt);

    /**
     * Der einzige Schreibweg auf eine bereits gespeicherte gescrapte Zeile (§4.4). Ein Feld wird nur geschrieben, wenn
     * der eingehende Wert vorhanden ist und sich unterscheidet; ein eingehendes {@code null} löscht nie einen
     * gespeicherten Wert. {@code searchState}, Preis und {@code scrapedAt} bleiben immer unverändert.
     */
    void refreshScrapedFields(long scrapedItemId, ScrapedRow row);

    /** Markiert die Zeile als {@code RESOLVED}: Aus ihr ist ein Katalogprodukt entstanden (§4.3). */
    void markResolved(long scrapedItemId);

    /**
     * Markiert die Zeile als {@code NOT_FOOD}, auch wenn sie schon gesucht wurde: Ein Waschmittel bleibt ein
     * Waschmittel. Eine {@code RESOLVED}-Zeile bleibt unverändert, denn aus ihr ist bereits ein Produkt entstanden.
     *
     * @return ob die Zeile jetzt {@code NOT_FOOD} ist
     */
    boolean markNotFood(long scrapedItemId);
}
