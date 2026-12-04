package de.foodplanner.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

import de.foodplanner.application.PriceScraper;
import de.foodplanner.application.PriceScraper.SnapshotReport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import picocli.CommandLine;

class AldiScrapeCommandTest {

    @Test
    void fetchInvokesScraperAndFullIsForwarded() {
        PriceScraper scraper = mock(PriceScraper.class);
        when(scraper.scrape(true)).thenReturn(new PriceScraper.ScrapeReport(1, 1, 0, 0));
        AldiScrapeCommand command = new AldiScrapeCommand(scraper);

        int exitCode = new CommandLine(command).execute("--fetch", "--full");

        assertThat(exitCode).isZero();
        verify(scraper).scrape(true);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void withoutFetchLoadsTheLatestSnapshotAndReportsItsIdentity(CapturedOutput output) {
        PriceScraper scraper = mock(PriceScraper.class);
        when(scraper.scrapeFromLatestSnapshot()).thenReturn(new SnapshotReport(
                "aldi-prices-20261130T120000.000000000Z.json.gz", "2026-11-30T12:00:00Z", 280));
        AldiScrapeCommand command = new AldiScrapeCommand(scraper);

        assertThat(new CommandLine(command).execute()).isZero();
        assertThat(output.getOut()).contains(
                "Aldi-Snapshot aldi-prices-20261130T120000.000000000Z.json.gz "
                        + "(2026-11-30T12:00:00Z): 280 Seiten eingelesen, keine Netzwerkanfrage");

        verify(scraper).scrapeFromLatestSnapshot();
        verify(scraper, never()).scrape(anyBoolean());
    }
}
