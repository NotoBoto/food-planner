package de.foodplanner.application;

import java.util.function.Consumer;

public interface PriceScraper {

    /**
     * Lädt Sitemap und Produktseiten live und gibt jede auslesbare Seite an {@code pages} weiter. Der Aufruf kann aus
     * mehreren Threads gleichzeitig kommen.
     */
    ScrapeReport scrape(boolean full, Consumer<ScrapedProductPage> pages);

    /** Liest den neuesten Snapshot und gibt jede auslesbare Seite an {@code pages} weiter. */
    SnapshotReport scrapeFromLatestSnapshot(Consumer<ScrapedProductPage> pages);

    default ScrapeReport scrape(boolean full) {
        return scrape(full, page -> { });
    }

    default SnapshotReport scrapeFromLatestSnapshot() {
        return scrapeFromLatestSnapshot(page -> { });
    }

    record ScrapeReport(int considered, int fetched, int skipped, int failed) {
    }

    record SnapshotReport(String fileName, String generatedAt, int pagesRead) {
    }
}
