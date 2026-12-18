package de.foodplanner.ingestion;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.stereotype.Component;

import de.foodplanner.application.PriceScraper;
import de.foodplanner.application.ScrapedProductPage;
import de.foodplanner.application.scrape.write.WriteOutcome;
import de.foodplanner.application.scrape.write.WriteScrapedRowCommand;
import de.foodplanner.application.scrape.write.WriteScrapedRowHandler;
import de.foodplanner.domain.ScrapedRowValidator;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Component
@Command(name = "aldi", description = "Liest den neuesten Snapshot oder lädt mit --fetch live.")
public class AldiScrapeCommand implements Runnable {

    @Option(names = "--fetch", description = "Lädt Sitemap und Produktseiten live.")
    private boolean fetch;

    @Option(names = "--full", description = "Lädt auch Seiten mit unverändertem lastmod neu.")
    private boolean full;

    private final PriceScraper scraper;
    private final ScrapedRowValidator validator;
    private final WriteScrapedRowHandler writer;

    public AldiScrapeCommand(PriceScraper scraper, ScrapedRowValidator validator, WriteScrapedRowHandler writer) {
        this.scraper = scraper;
        this.validator = validator;
        this.writer = writer;
    }

    @Override
    public void run() {
        Tally tally = new Tally();
        if (fetch) {
            PriceScraper.ScrapeReport report = scraper.scrape(full, page -> write(page, tally));
            System.out.printf("Aldi: %d betrachtet, %d geladen, %d übersprungen, %d fehlgeschlagen%n",
                    report.considered(), report.fetched(), report.skipped(), report.failed());
        } else {
            PriceScraper.SnapshotReport report = scraper.scrapeFromLatestSnapshot(page -> write(page, tally));
            System.out.printf("Aldi-Snapshot %s (%s): %d Seiten eingelesen, keine Netzwerkanfrage%n",
                    report.fileName(), report.generatedAt(), report.pagesRead());
        }
        System.out.println(tally);
    }

    /**
     * Validiert die Zeile (§6.1) und gibt sie an die Verzweigung; kann aus mehreren Threads kommen. Ein Fehler beim
     * Schreiben wird gezählt und weitergereicht: Der Scraper loggt ihn und speichert die Seite dann nicht als erledigt.
     */
    private void write(ScrapedProductPage page, Tally tally) {
        validator.validate(page.product()).ifPresentOrElse(row -> {
            try {
                tally.count(writer.handle(new WriteScrapedRowCommand(page.pageUrl(), row, page.fetchedAt())));
            } catch (RuntimeException exception) {
                tally.writeFailed.incrementAndGet();
                throw exception;
            }
        }, tally.invalid::incrementAndGet);
    }

    private static final class Tally {

        private final Map<WriteOutcome, AtomicInteger> outcomes = new EnumMap<>(WriteOutcome.class);
        private final AtomicInteger invalid = new AtomicInteger();
        private final AtomicInteger writeFailed = new AtomicInteger();

        Tally() {
            for (WriteOutcome outcome : WriteOutcome.values()) {
                outcomes.put(outcome, new AtomicInteger());
            }
        }

        void count(WriteOutcome outcome) {
            outcomes.get(outcome).incrementAndGet();
        }

        @Override
        public String toString() {
            return String.format("Geschrieben: %d neue oder gefundene Aldi-Produkte, %d Preise für gebundene Seiten, "
                            + "%d neu zum Review eingereiht, %d aufgefrischt, %d Non-Food, %d ungültig verworfen, "
                            + "%d nicht geschrieben (beim nächsten Lauf erneut)",
                    outcomes.get(WriteOutcome.ALDI_PRODUCT).get(),
                    outcomes.get(WriteOutcome.PRICE_FOR_BOUND_PRODUCT).get(),
                    outcomes.get(WriteOutcome.QUEUED).get(),
                    outcomes.get(WriteOutcome.REFRESHED).get(),
                    outcomes.get(WriteOutcome.NOT_FOOD).get(),
                    invalid.get(),
                    writeFailed.get());
        }
    }
}
