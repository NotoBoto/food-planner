package de.foodplanner.infrastructure.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import de.foodplanner.application.ScrapedPageRepository;
import de.foodplanner.application.port.CategoryCount;
import de.foodplanner.application.port.PageRequest;
import de.foodplanner.application.port.PagedResult;
import de.foodplanner.application.port.ProductRepository;
import de.foodplanner.application.port.ReviewBlock;
import de.foodplanner.application.port.ReviewFilter;
import de.foodplanner.application.port.ReviewRepository;
import de.foodplanner.application.port.UnmatchedRow;
import de.foodplanner.application.scrape.write.WriteOutcome;
import de.foodplanner.application.scrape.write.WriteScrapedRowCommand;
import de.foodplanner.application.scrape.write.WriteScrapedRowHandler;
import de.foodplanner.domain.Per100g;
import de.foodplanner.domain.ScrapedRow;
import de.foodplanner.domain.SearchState;
import de.foodplanner.domain.product.Unit;
import de.foodplanner.infrastructure.InfrastructureTestApplication;
import de.foodplanner.infrastructure.JdbcScrapedPageRepository;
import de.foodplanner.infrastructure.PostgresTestConfiguration;
import de.foodplanner.infrastructure.review.JdbcReviewRepository;

/**
 * Der Handler als Spring-Bean, ohne Test-Transaktion: Nur so wirkt {@code @Transactional} an
 * {@link WriteScrapedRowHandler#handle} wie in der Ingestion. Geprüft wird, dass eine Zeile ganz oder gar nicht
 * geschrieben wird und dass parallele Seiten mit derselben Artikelnummer genau ein Produkt anlegen.
 *
 * <p>Die Tests committen wirklich; {@link #cleanUp()} leert die Tabellen davor und danach.
 */
@SpringBootTest(classes = InfrastructureTestApplication.class)
@Import({PostgresTestConfiguration.class, JdbcProductRepository.class, JdbcScrapedPageRepository.class,
        ScrapeWriteTransactionTest.HandlerConfiguration.class})
class ScrapeWriteTransactionTest {

    private static final Instant T1 = Instant.parse("2026-12-01T10:00:00Z");
    private static final Per100g MILK = new Per100g(new BigDecimal("64"), new BigDecimal("3.4"),
            new BigDecimal("3.5"), new BigDecimal("4.8"));

    @Autowired
    WriteScrapedRowHandler handler;

    @Autowired
    FailingReview review;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    @AfterEach
    void cleanUp() {
        review.failOnResolve = false;
        jdbc.sql("TRUNCATE product, price, scraped_item, scraped_page, off_candidate RESTART IDENTITY CASCADE")
                .update();
    }

    @Test
    void aFailingRowLeavesNothingHalfWritten() {
        review.failOnResolve = true;
        URI page = URI.create("https://www.aldi-sued.de/produkt/milch-1000");

        assertThatThrownBy(() -> write(page, "1000"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("markResolved schlägt fehl");

        assertThat(count("product")).isZero();
        assertThat(count("price")).isZero();
        assertThat(count("scraped_item")).isZero();
        assertThat(count("scraped_page")).isZero();
    }

    @Test
    void parallelPagesWithTheSameSkuCreateOneProduct() throws Exception {
        URI first = URI.create("https://www.aldi-sued.de/produkt/milch-1000-a");
        URI second = URI.create("https://www.aldi-sued.de/produkt/milch-1000-b");
        CountDownLatch start = new CountDownLatch(1);

        List<WriteOutcome> outcomes;
        try (var executor = Executors.newFixedThreadPool(2)) {
            List<Callable<WriteOutcome>> tasks = List.of(
                    () -> {
                        start.await();
                        return write(first, "1000");
                    },
                    () -> {
                        start.await();
                        return write(second, "1000");
                    });
            List<Future<WriteOutcome>> futures = tasks.stream().map(executor::submit).toList();
            start.countDown();
            outcomes = futures.stream().map(ScrapeWriteTransactionTest::join).toList();
        }

        assertThat(outcomes).containsOnly(WriteOutcome.ALDI_PRODUCT);
        assertThat(count("product")).isOne();
        assertThat(jdbc.sql("SELECT count(*) FROM price WHERE is_current").query(Long.class).single()).isOne();
        assertThat(jdbc.sql("SELECT count(*) FROM scraped_page WHERE product_id IS NOT NULL")
                .query(Long.class).single()).isEqualTo(2);
        assertThat(jdbc.sql("SELECT count(*) FROM scraped_item WHERE search_state = 'RESOLVED'")
                .query(Long.class).single()).isEqualTo(2);
    }

    private WriteOutcome write(URI page, String sku) {
        ScrapedRow row = new ScrapedRow("Milch 1 l", 119, page.toString(), "Milch", null, sku, MILK, "pro 100 ml",
                1000, Unit.ML, false);
        return handler.handle(new WriteScrapedRowCommand(page, row, T1));
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }

    private static WriteOutcome join(Future<WriteOutcome> future) {
        try {
            return future.get();
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
    }

    /** Der Handler wie in der Ingestion als Bean, damit Spring ihn in eine Transaktion hüllt. */
    @TestConfiguration(proxyBeanMethods = false)
    static class HandlerConfiguration {

        @Bean
        FailingReview failingReview(JdbcClient jdbc) {
            return new FailingReview(new JdbcReviewRepository(jdbc));
        }

        @Bean
        WriteScrapedRowHandler writeScrapedRowHandler(ScrapedPageRepository pages, ProductRepository products,
                FailingReview review) {
            return new WriteScrapedRowHandler(pages, products, review);
        }
    }

    /** Wirft auf Wunsch beim letzten Schritt des Aldi-Wegs, nachdem Produkt, Preis und Bindung geschrieben sind. */
    static final class FailingReview implements ReviewRepository {

        private final ReviewRepository delegate;
        volatile boolean failOnResolve;

        FailingReview(ReviewRepository delegate) {
            this.delegate = delegate;
        }

        @Override
        public Optional<Long> scrapedItemIdByUrl(String url) {
            return delegate.scrapedItemIdByUrl(url);
        }

        @Override
        public long enqueue(ScrapedRow row, SearchState state, Instant scrapedAt) {
            return delegate.enqueue(row, state, scrapedAt);
        }

        @Override
        public void refreshScrapedFields(long scrapedItemId, ScrapedRow row) {
            delegate.refreshScrapedFields(scrapedItemId, row);
        }

        @Override
        public void markResolved(long scrapedItemId) {
            if (failOnResolve) {
                throw new IllegalStateException("markResolved schlägt fehl");
            }
            delegate.markResolved(scrapedItemId);
        }

        @Override
        public boolean markNotFood(long scrapedItemId) {
            return delegate.markNotFood(scrapedItemId);
        }

        @Override
        public PagedResult<ReviewBlock> blocks(ReviewFilter filter, PageRequest page) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<CategoryCount> categories() {
            throw new UnsupportedOperationException();
        }

        @Override
        public PagedResult<UnmatchedRow> unmatched(PageRequest page) {
            throw new UnsupportedOperationException();
        }
    }
}
