package de.foodplanner.application;

public interface PriceScraper {

    ScrapeReport scrape(boolean full);

    SnapshotReport scrapeFromLatestSnapshot();

    record ScrapeReport(int considered, int fetched, int skipped, int failed) {
    }

    record SnapshotReport(String fileName, String generatedAt, int pagesRead) {
    }
}
