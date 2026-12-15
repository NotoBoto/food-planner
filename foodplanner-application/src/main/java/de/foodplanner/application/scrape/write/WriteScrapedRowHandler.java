package de.foodplanner.application.scrape.write;

import java.util.Optional;

import org.springframework.transaction.annotation.Transactional;

import de.foodplanner.application.ScrapedPageRepository;
import de.foodplanner.application.port.NewAldiProduct;
import de.foodplanner.application.port.ProductRepository;
import de.foodplanner.application.port.ReviewRepository;
import de.foodplanner.domain.ScrapedRow;
import de.foodplanner.domain.SearchState;

/**
 * Die Verzweigung beim Schreiben eines Scrapes (§4.3, §6.1). Jede Zeile läuft in einer eigenen Transaktion, damit eine
 * fehlerhafte Zeile keine anderen mitreißt und kein halb angelegtes Produkt zurückbleibt.
 *
 * <ol>
 *   <li>Seite schon an ein Produkt gebunden → nur neuen Preis erfassen, nichts einreihen.</li>
 *   <li>Non-Food-Kategorie → als {@code NOT_FOOD} speichern, nie suchen.</li>
 *   <li>Alle vier Makros, Artikelnummer und Packungsgröße → Produkt ({@code source = ALDI}) per SKU anlegen oder
 *       finden, Preis erfassen, Seite binden, Zeile {@code RESOLVED}.</li>
 *   <li>Alles andere → als {@code NOT_SEARCHED} für {@code search-off} und das Review einreihen.</li>
 * </ol>
 *
 * <p>Kein {@code @Service}: Die Ingestion erzeugt den Handler als Bean, denn nur sie hat ein
 * {@link ScrapedPageRepository}. Die API scannt dasselbe Paket und soll ihn nicht auflösen müssen.
 */
public class WriteScrapedRowHandler {

    /** Name der Preisquelle, wie in {@code price.source_name}. */
    static final String ALDI_SOURCE_NAME = "aldi-sued.de";

    private final ScrapedPageRepository pages;
    private final ProductRepository products;
    private final ReviewRepository review;

    public WriteScrapedRowHandler(ScrapedPageRepository pages, ProductRepository products, ReviewRepository review) {
        this.pages = pages;
        this.products = products;
        this.review = review;
    }

    @Transactional
    public WriteOutcome handle(WriteScrapedRowCommand command) {
        ScrapedRow row = command.row();

        Optional<Long> boundProduct = pages.boundProductId(command.pageUrl());
        if (boundProduct.isPresent()) {
            products.recordPrice(boundProduct.get(), row.priceCents(), ALDI_SOURCE_NAME, command.scrapedAt());
            return WriteOutcome.PRICE_FOR_BOUND_PRODUCT;
        }

        if (row.notFood()) {
            Stored stored = store(row, SearchState.NOT_FOOD, command);
            // Auch eine schon gespeicherte Zeile wird NOT_FOOD, sobald ihre Kategorie konfiguriert ist; nur eine Zeile,
            // aus der schon ein Produkt entstanden ist, bleibt RESOLVED.
            if (stored.created() || review.markNotFood(stored.id())) {
                return WriteOutcome.NOT_FOOD;
            }
            return WriteOutcome.REFRESHED;
        }

        Optional<NewAldiProduct> complete = describesProduct(row);
        if (complete.isPresent()) {
            long productId = products.findOrCreateAldiProduct(complete.get());
            products.recordPrice(productId, row.priceCents(), ALDI_SOURCE_NAME, command.scrapedAt());
            pages.bind(command.pageUrl(), productId, command.scrapedAt());
            Stored stored = store(row, SearchState.RESOLVED, command);
            review.markResolved(stored.id());
            return WriteOutcome.ALDI_PRODUCT;
        }

        return store(row, SearchState.NOT_SEARCHED, command).created() ? WriteOutcome.QUEUED : WriteOutcome.REFRESHED;
    }

    /**
     * Legt die gescrapte Zeile an oder frischt die vorhandene auf. Der Zustand einer vorhandenen Zeile bleibt, wie er
     * ist; {@code RESOLVED} und {@code NOT_FOOD} setzt der Aufrufer gesondert.
     */
    private Stored store(ScrapedRow row, SearchState initialState, WriteScrapedRowCommand command) {
        Optional<Long> existing = review.scrapedItemIdByUrl(row.url());
        if (existing.isPresent()) {
            review.refreshScrapedFields(existing.get(), row);
            return new Stored(existing.get(), false);
        }
        return new Stored(review.enqueue(row, initialState, command.scrapedAt()), true);
    }

    /** @param created ob die Zeile neu angelegt und nicht nur aufgefrischt wurde */
    private record Stored(long id, boolean created) {
    }

    /**
     * Weg 1 aus §4.3: nur mit allen vier Makros, einer Artikelnummer und einer Packungsgröße. Ohne Einheit geht die
     * Zeile ins Review, statt stillschweigend Gramm anzunehmen.
     */
    private static Optional<NewAldiProduct> describesProduct(ScrapedRow row) {
        if (row.nutrition() == null || row.packageGrams() == null || row.unit() == null
                || row.aldiSku() == null || row.aldiSku().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new NewAldiProduct(row.aldiSku().strip(), row.rawName(), row.category(),
                row.packageGrams(), row.unit(), row.nutrition()));
    }
}
