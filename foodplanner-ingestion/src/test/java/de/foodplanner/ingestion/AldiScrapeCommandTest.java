package de.foodplanner.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import de.foodplanner.application.PriceScraper;
import de.foodplanner.application.PriceScraper.SnapshotReport;
import de.foodplanner.application.ScrapedProductPage;
import de.foodplanner.application.scrape.write.WriteOutcome;
import de.foodplanner.application.scrape.write.WriteScrapedRowCommand;
import de.foodplanner.application.scrape.write.WriteScrapedRowHandler;
import de.foodplanner.domain.RawProduct;
import de.foodplanner.domain.ScrapedRowValidator;
import de.foodplanner.domain.product.Unit;
import picocli.CommandLine;

@ExtendWith(OutputCaptureExtension.class)
class AldiScrapeCommandTest {

    private static final URI PAGE = URI.create("https://www.aldi-sued.de/produkt/waschmittel");
    private static final Instant FETCHED = Instant.parse("2026-12-01T10:00:00Z");

    private final PriceScraper scraper = mock(PriceScraper.class);
    private final WriteScrapedRowHandler writer = mock(WriteScrapedRowHandler.class);

    @Test
    void fetchInvokesScraperAndFullIsForwarded() {
        when(scraper.scrape(eq(true), any())).thenReturn(new PriceScraper.ScrapeReport(1, 1, 0, 0));

        int exitCode = new CommandLine(command(Set.of())).execute("--fetch", "--full");

        assertThat(exitCode).isZero();
        verify(scraper).scrape(eq(true), any());
    }

    @Test
    void withoutFetchLoadsTheLatestSnapshotAndReportsItsIdentity(CapturedOutput output) {
        when(scraper.scrapeFromLatestSnapshot(any())).thenReturn(new SnapshotReport(
                "aldi-prices-20261130T120000.000000000Z.json.gz", "2026-11-30T12:00:00Z", 280));

        assertThat(new CommandLine(command(Set.of())).execute()).isZero();
        assertThat(output.getOut()).contains(
                "Aldi-Snapshot aldi-prices-20261130T120000.000000000Z.json.gz "
                        + "(2026-11-30T12:00:00Z): 280 Seiten eingelesen, keine Netzwerkanfrage");

        verify(scraper).scrapeFromLatestSnapshot(any());
        verify(scraper, never()).scrape(anyBoolean(), any());
    }

    @Test
    void aConfiguredNonFoodCategoryReachesTheWriterAsNotFood(CapturedOutput output) {
        handOn(product("Waschmittel 20 WL", List.of("Startseite", "Haushaltsartikel", "Waschmittel")));
        when(writer.handle(any())).thenReturn(WriteOutcome.NOT_FOOD);

        assertThat(new CommandLine(command(Set.of("Haushaltsartikel"))).execute()).isZero();

        WriteScrapedRowCommand written = written();
        assertThat(written.row().notFood()).isTrue();
        assertThat(written.pageUrl()).isEqualTo(PAGE);
        assertThat(written.scrapedAt()).isEqualTo(FETCHED);
        assertThat(output.getOut()).contains("1 Non-Food");
    }

    @Test
    void withoutConfiguredCategoriesNothingIsMarkedNotFood() {
        handOn(product("Waschmittel 20 WL", List.of("Startseite", "Haushaltsartikel", "Waschmittel")));
        when(writer.handle(any())).thenReturn(WriteOutcome.QUEUED);

        new CommandLine(command(Set.of())).execute();

        assertThat(written().row().notFood()).isFalse();
    }

    @Test
    void invalidRowsAreDroppedBeforeWriting(CapturedOutput output) {
        handOn(product("", List.of()));

        new CommandLine(command(Set.of())).execute();

        verify(writer, never()).handle(any());
        assertThat(output.getOut()).contains("1 ungültig verworfen");
    }

    @SuppressWarnings("unchecked")
    @Test
    void aFailedWriteIsCountedAndHandedBackToTheScraper(CapturedOutput output) {
        AtomicReference<RuntimeException> seenByScraper = new AtomicReference<>();
        when(scraper.scrapeFromLatestSnapshot(any())).thenAnswer(invocation -> {
            try {
                ((Consumer<ScrapedProductPage>) invocation.getArgument(0)).accept(new ScrapedProductPage(PAGE,
                        product("Milch 1 l", List.of("Milch")), FETCHED));
            } catch (RuntimeException exception) {
                seenByScraper.set(exception);
            }
            return new SnapshotReport("aldi-prices-x.json.gz", "2026-12-01T10:00:00Z", 1);
        });
        when(writer.handle(any())).thenThrow(new IllegalStateException("Constraint verletzt"));

        assertThat(new CommandLine(command(Set.of())).execute()).isZero();

        assertThat(seenByScraper.get()).hasMessage("Constraint verletzt");
        assertThat(output.getOut()).contains("1 nicht geschrieben");
    }

    private AldiScrapeCommand command(Set<String> nonFoodCategories) {
        return new AldiScrapeCommand(scraper, new ScrapedRowValidator(nonFoodCategories), writer);
    }

    @SuppressWarnings("unchecked")
    private void handOn(RawProduct product) {
        when(scraper.scrapeFromLatestSnapshot(any())).thenAnswer(invocation -> {
            ((Consumer<ScrapedProductPage>) invocation.getArgument(0))
                    .accept(new ScrapedProductPage(PAGE, product, FETCHED));
            return new SnapshotReport("aldi-prices-x.json.gz", "2026-12-01T10:00:00Z", 1);
        });
    }

    private WriteScrapedRowCommand written() {
        ArgumentCaptor<WriteScrapedRowCommand> captor = ArgumentCaptor.forClass(WriteScrapedRowCommand.class);
        verify(writer).handle(captor.capture());
        return captor.getValue();
    }

    private static RawProduct product(String name, List<String> categoryPath) {
        return new RawProduct(name, 399L, PAGE.toString(), categoryPath, null, "4711", null, null, 1500, Unit.G);
    }
}
