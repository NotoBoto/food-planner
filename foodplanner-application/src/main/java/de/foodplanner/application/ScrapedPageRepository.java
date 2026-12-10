package de.foodplanner.application;

import java.net.URI;
import java.time.Instant;
import java.util.Optional;

public interface ScrapedPageRepository {

    Optional<ScrapedPage> findByUrl(URI url);

    void save(ScrapedPage page);

    /** @return das Produkt, an das die Seite gebunden ist, oder leer, wenn sie ungebunden oder unbekannt ist (§6.1) */
    Optional<Long> boundProductId(URI url);

    /**
     * Bindet die Seite an das Produkt. Eine noch unbekannte Seite wird mit {@code fetchedAt} angelegt; bei einer
     * bekannten bleiben {@code lastModified} und {@code fetchedAt} unverändert.
     */
    void bind(URI url, long productId, Instant fetchedAt);
}
