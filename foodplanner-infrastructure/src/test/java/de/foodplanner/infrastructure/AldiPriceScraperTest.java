package de.foodplanner.infrastructure;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.configureFor;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import de.foodplanner.application.PriceScraper.ScrapeReport;
import de.foodplanner.application.PriceScraper.SnapshotReport;
import de.foodplanner.application.ScrapedPage;
import de.foodplanner.application.ScrapedPageRepository;
import de.foodplanner.application.ScrapedProductPage;
import de.foodplanner.domain.RawProduct;
import de.foodplanner.infrastructure.aldi.AldiProductParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

class AldiPriceScraperTest {

    /** Für Tests, in denen nur Abruf und Snapshot zählen, nicht das Schreiben. */
    private static final Consumer<ScrapedProductPage> IGNORE = page -> { };

    @TempDir
    Path snapshotDir;

    private WireMockServer server;
    private Map<URI, ScrapedPage> pages;
    private ScrapedPageRepository pageRepository;
    private Clock clock;
    private HttpProperties http;
    private RequestGate gate;
    private AldiPriceScraper scraper;
    private AldiPriceSnapshotStore snapshots;

    @BeforeEach
    void setUp() {
        server = new WireMockServer(0);
        server.start();
        configureFor(server.port());
        pages = new HashMap<>();
        clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        http = new HttpProperties("FoodPlannerTest/1.0 (mailto:test@foodplanner.dev)");
        gate = new RequestGate(clock, duration -> { }, Duration.ZERO);
        snapshots = new AldiPriceSnapshotStore(snapshotDir, clock);
        pageRepository = new InMemoryPages();
        scraper = createScraper(100);
    }

    @AfterEach
    void tearDown() {
        server.stop();
    }

    @Test
    void refusesForbiddenSitemapBeforeLoadingProducts() {
        stubFor(get(urlEqualTo("/robots.txt")).willReturn(aResponse()
                .withBody("User-agent: *\nDisallow: /sitemap_products.xml\n")));

        assertThatThrownBy(() -> scraper.scrape(false, IGNORE))
                .hasMessageContaining("robots.txt verbietet");
        server.verify(0, getRequestedFor(urlEqualTo("/product/1")));
    }

    @Test
    void refusesForbiddenProductBeforeLoadingIt() {
        stubFor(get(urlEqualTo("/robots.txt")).willReturn(aResponse()
                .withBody("User-agent: *\nDisallow: /product/\n")));
        stubFor(get(urlEqualTo("/sitemap_products.xml")).willReturn(aResponse()
                .withBody("""
                        <?xml version="1.0" encoding="UTF-8"?>
                        <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                          <url><loc>%s/product/1</loc></url>
                        </urlset>
                        """.formatted(server.baseUrl()))));

        assertThatThrownBy(() -> scraper.scrape(false, IGNORE))
                .hasMessageContaining("robots.txt verbietet");
        server.verify(0, getRequestedFor(urlEqualTo("/product/1")));
    }

    @Test
    void missingRobotsTxtAllowsAllPaths() {
        stubFor(get(urlEqualTo("/robots.txt")).willReturn(aResponse().withStatus(404)));
        stubFor(get(urlEqualTo("/sitemap_products.xml")).willReturn(aResponse()
                .withBody("""
                        <?xml version="1.0" encoding="UTF-8"?>
                        <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                          <url><loc>%s/product/1</loc></url>
                        </urlset>
                        """.formatted(server.baseUrl()))));
        stubFor(get(urlEqualTo("/product/1")).willReturn(aResponse().withStatus(200)));

        assertThat(scraper.scrape(false, IGNORE).fetched()).isEqualTo(1);
        server.verify(1, getRequestedFor(urlEqualTo("/product/1")));
    }

    @Test
    void liveFetchWritesPagesFullSitemapAndCoverageToSnapshot() throws IOException {
        scraper = createScraper(2);
        stubFor(get(urlEqualTo("/robots.txt")).willReturn(aResponse().withStatus(404)));
        stubFor(get(urlEqualTo("/sitemap_products.xml")).willReturn(aResponse()
                .withBody("""
                        <?xml version="1.0" encoding="UTF-8"?>
                        <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                          <url><loc>%s/product/1</loc></url>
                          <url><loc>%s/product/2</loc></url>
                          <url><loc>%s/product/3</loc></url>
                        </urlset>
                        """.formatted(server.baseUrl(), server.baseUrl(), server.baseUrl()))));
        stubFor(get(urlEqualTo("/product/1")).willReturn(aResponse().withBody("<html>one</html>")));
        stubFor(get(urlEqualTo("/product/2")).willReturn(aResponse().withStatus(404)));

        assertThat(scraper.scrape(true, IGNORE)).isEqualTo(
                new ScrapeReport(2, 1, 0, 1));

        AldiPriceSnapshotStore.Snapshot snapshot = snapshots.readLatest();
        assertThat(snapshot.sitemapUrls()).containsExactly(
                server.baseUrl() + "/product/1",
                server.baseUrl() + "/product/2",
                server.baseUrl() + "/product/3");
        assertThat(snapshot.pages()).singleElement().satisfies(page -> {
            assertThat(page.url()).isEqualTo(server.baseUrl() + "/product/1");
            assertThat(page.html()).isEqualTo("<html>one</html>");
        });
        assertThat(snapshot.coverage()).isEqualTo(new AldiPriceSnapshotStore.Coverage(2, 1, 0, 1));
        assertThat(snapshot.generatedAt()).isEqualTo("2026-01-01T00:00:00Z");
        assertThat(snapshotDir.resolve("aldi-prices-20260101T000000.000000000Z.json.gz")).exists();
        assertThat(readSnapshotJson())
                .contains("\"generatedAt\"", "\"sitemapUrls\"", "\"coverage\"", "\"considered\"")
                .doesNotContain("\"generated_at\"", "\"sitemap_urls\"");
    }

    @Test
    void snapshotReplayDoesNotMakeNetworkRequests() {
        URI productUrl = URI.create(server.baseUrl() + "/product/1");
        snapshots.write(
                List.of(new AldiPriceSnapshotStore.SnapshotPage(productUrl.toString(), null,
                        "2026-01-01T00:00:00Z", "<html>one</html>")),
                List.of(productUrl.toString(), server.baseUrl() + "/product/2"),
                new ScrapeReport(2, 1, 0, 1));

        assertThat(scraper.scrapeFromLatestSnapshot(IGNORE)).isEqualTo(
                new SnapshotReport(
                        "aldi-prices-20260101T000000.000000000Z.json.gz",
                        "2026-01-01T00:00:00Z", 1));

        server.verify(0, getRequestedFor(anyUrl()));
        assertThat(pages).containsKey(productUrl);
    }

    @Test
    void snapshotRoundTripKeepsTheSameParsedProduct() throws Exception {
        String html = Files.readString(
                Path.of("src", "test", "resources", "fixtures", "aldi",
                        "weihenstephan-h-milch-3-5-1-l-000000000000203338.html"));
        URI productUrl = URI.create(
                "https://www.aldi-sued.de/produkt/weihenstephan-h-milch-3-5-1-l-000000000000203338");
        AldiProductParser parser = new AldiProductParser();
        RawProduct liveProduct = parser.parse(html, productUrl.toString()).orElseThrow();
        snapshots.write(List.of(new AldiPriceSnapshotStore.SnapshotPage(
                        productUrl.toString(), null, "2026-01-01T00:00:00Z", html)),
                List.of(productUrl.toString()),
                new ScrapeReport(1, 1, 0, 0));

        AldiPriceSnapshotStore.Snapshot snapshot = snapshots.readLatest();
        RawProduct snapshotProduct = parser.parse(
                snapshot.pages().getFirst().html(), snapshot.pages().getFirst().url()).orElseThrow();

        assertThat(snapshotProduct).isEqualTo(liveProduct);
        assertThat(Files.size(snapshotDir.resolve("aldi-prices-20260101T000000.000000000Z.json.gz")))
                .isLessThan(html.getBytes(StandardCharsets.UTF_8).length);
    }

    @Test
    void snapshotReplayHandsEveryParsedPageOnWithItsPageUrlAndFetchTime() throws Exception {
        String html = Files.readString(
                Path.of("src", "test", "resources", "fixtures", "aldi",
                        "weihenstephan-h-milch-3-5-1-l-000000000000203338.html"));
        URI productUrl = URI.create(
                "https://www.aldi-sued.de/produkt/weihenstephan-h-milch-3-5-1-l-000000000000203338");
        snapshots.write(List.of(
                        new AldiPriceSnapshotStore.SnapshotPage(productUrl.toString(), null, "2026-01-01T00:00:00Z", html),
                        new AldiPriceSnapshotStore.SnapshotPage(server.baseUrl() + "/kaputt", null,
                                "2026-01-01T00:00:00Z", "<html>kein Produkt</html>")),
                List.of(productUrl.toString()),
                new ScrapeReport(2, 2, 0, 0));
        List<ScrapedProductPage> handedOn = new ArrayList<>();

        scraper.scrapeFromLatestSnapshot(handedOn::add);

        assertThat(handedOn).singleElement().satisfies(page -> {
            assertThat(page.pageUrl()).isEqualTo(productUrl);
            assertThat(page.fetchedAt()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
            assertThat(page.product()).isEqualTo(new AldiProductParser().parse(html, productUrl.toString()).orElseThrow());
        });
        assertThat(pages).containsKey(productUrl);
    }

    @Test
    void missingSnapshotFailsWithAnActionableMessage() {
        assertThatThrownBy(() -> scraper.scrapeFromLatestSnapshot(IGNORE))
                .hasMessageContaining("Kein Aldi-Snapshot")
                .hasMessageContaining("--fetch");
        server.verify(0, getRequestedFor(anyUrl()));
    }

    @Test
    void newestSnapshotIsSelectedByChronologicalFilename() {
        AldiPriceSnapshotStore older = new AldiPriceSnapshotStore(snapshotDir,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
        AldiPriceSnapshotStore newer = new AldiPriceSnapshotStore(snapshotDir,
                Clock.fixed(Instant.parse("2026-02-01T00:00:00Z"), ZoneOffset.UTC));
        var emptyReport = new ScrapeReport(0, 0, 0, 0);
        older.write(List.of(), List.of(), emptyReport);
        newer.write(List.of(), List.of(), emptyReport);

        assertThat(older.readLatest().generatedAt()).isEqualTo("2026-02-01T00:00:00Z");
    }

    @Test
    void repeatedTooManyRequestsForRobotsTxtAbortsBeforeSitemap() {
        stubFor(get(urlEqualTo("/robots.txt")).willReturn(aResponse().withStatus(429)));

        assertThatThrownBy(() -> scraper.scrape(false, IGNORE))
                .hasMessageContaining("HTTP 429");
        server.verify(0, getRequestedFor(urlEqualTo("/sitemap_products.xml")));
        server.verify(0, getRequestedFor(urlEqualTo("/product/1")));
    }

    @Test
    void skipsUnchangedLastmodButFetchesEntriesWithoutLastmodAgain() {
        stubFor(get(urlEqualTo("/robots.txt")).willReturn(aResponse()
                .withBody("User-agent: *\nAllow: /\n")));
        stubFor(get(urlEqualTo("/sitemap_products.xml")).willReturn(aResponse()
                .withBody("""
                        <?xml version="1.0" encoding="UTF-8"?>
                        <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                          <url><loc>%s/product/1</loc><lastmod>2026-01-01T00:00:00Z</lastmod></url>
                          <url><loc>%s/product/2</loc></url>
                        </urlset>
                        """.formatted(server.baseUrl(), server.baseUrl()))));
        stubFor(get(urlEqualTo("/product/1")).willReturn(aResponse().withStatus(200)));
        stubFor(get(urlEqualTo("/product/2")).willReturn(aResponse().withStatus(200)));

        ScrapedPage existing = new ScrapedPage(
                URI.create(server.baseUrl() + "/product/1"),
                Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-01T00:00:00Z"));
        pages.put(existing.url(), existing);
        snapshots.write(List.of(new AldiPriceSnapshotStore.SnapshotPage(
                        existing.url().toString(), existing.lastModified().toString(),
                        existing.fetchedAt().toString(), "<html>product 1</html>")),
                List.of(existing.url().toString()),
                new ScrapeReport(1, 1, 0, 0));

        assertThat(scraper.scrape(false, IGNORE)).isEqualTo(new ScrapeReport(2, 1, 1, 0));
        scraper.scrape(false, IGNORE);
        server.verify(2, getRequestedFor(urlEqualTo("/product/2")));
        assertThat(snapshots.readLatest().pages())
                .extracting(AldiPriceSnapshotStore.SnapshotPage::url)
                .contains(server.baseUrl() + "/product/1");
    }

    @Test
    void aFailedWriteNeitherAbortsTheRunNorMarksThePageDone() throws IOException {
        String html = Files.readString(
                Path.of("src", "test", "resources", "fixtures", "aldi",
                        "weihenstephan-h-milch-3-5-1-l-000000000000203338.html"));
        stubFor(get(urlEqualTo("/robots.txt")).willReturn(aResponse().withStatus(404)));
        stubFor(get(urlEqualTo("/sitemap_products.xml")).willReturn(aResponse()
                .withBody("""
                        <?xml version="1.0" encoding="UTF-8"?>
                        <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                          <url><loc>%s/product/1</loc><lastmod>2026-01-01T00:00:00Z</lastmod></url>
                          <url><loc>%s/product/2</loc><lastmod>2026-01-01T00:00:00Z</lastmod></url>
                        </urlset>
                        """.formatted(server.baseUrl(), server.baseUrl()))));
        stubFor(get(urlEqualTo("/product/1")).willReturn(aResponse().withBody(html)));
        stubFor(get(urlEqualTo("/product/2")).willReturn(aResponse().withBody(html)));
        URI failing = URI.create(server.baseUrl() + "/product/1");
        URI working = URI.create(server.baseUrl() + "/product/2");
        List<URI> written = new ArrayList<>();

        ScrapeReport first = scraper.scrape(false, page -> {
            if (page.pageUrl().equals(failing)) {
                throw new IllegalStateException("Constraint verletzt");
            }
            synchronized (written) {
                written.add(page.pageUrl());
            }
        });

        assertThat(first).isEqualTo(new ScrapeReport(2, 2, 0, 0));
        assertThat(written).containsExactly(working);
        assertThat(pages).containsKey(working).doesNotContainKey(failing);

        written.clear();
        assertThat(scraper.scrape(false, page -> written.add(page.pageUrl()))).isEqualTo(new ScrapeReport(2, 1, 1, 0));
        assertThat(written).containsExactly(failing);
        server.verify(2, getRequestedFor(urlEqualTo("/product/1")));
        server.verify(1, getRequestedFor(urlEqualTo("/product/2")));
    }

    @Test
    void aFailedWriteDuringSnapshotReplayDoesNotStopTheOtherPages() throws IOException {
        String html = Files.readString(
                Path.of("src", "test", "resources", "fixtures", "aldi",
                        "weihenstephan-h-milch-3-5-1-l-000000000000203338.html"));
        URI failing = URI.create("https://www.aldi-sued.de/produkt/a");
        URI working = URI.create("https://www.aldi-sued.de/produkt/b");
        snapshots.write(List.of(
                        new AldiPriceSnapshotStore.SnapshotPage(failing.toString(), null, "2026-01-01T00:00:00Z", html),
                        new AldiPriceSnapshotStore.SnapshotPage(working.toString(), null, "2026-01-01T00:00:00Z", html)),
                List.of(failing.toString(), working.toString()),
                new ScrapeReport(2, 2, 0, 0));
        List<URI> written = new ArrayList<>();

        scraper.scrapeFromLatestSnapshot(page -> {
            if (page.pageUrl().equals(failing)) {
                throw new IllegalStateException("Constraint verletzt");
            }
            written.add(page.pageUrl());
        });

        assertThat(written).containsExactly(working);
        assertThat(pages).containsKey(working).doesNotContainKey(failing);
    }

    @Test
    void incrementalRunCarriesUnchangedPagesIntoTheNewestSnapshot() throws IOException {
        stubFor(get(urlEqualTo("/robots.txt")).willReturn(aResponse().withStatus(404)));
        stubFor(get(urlEqualTo("/sitemap_products.xml")).willReturn(aResponse()
                .withBody("""
                        <?xml version="1.0" encoding="UTF-8"?>
                        <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                          <url><loc>%s/product/1</loc><lastmod>2026-01-01T00:00:00Z</lastmod></url>
                        </urlset>
                        """.formatted(server.baseUrl()))));
        stubFor(get(urlEqualTo("/product/1")).willReturn(aResponse().withBody("<html>product 1</html>")));

        assertThat(scraper.scrape(true, IGNORE).fetched()).isEqualTo(1);
        assertThat(scraper.scrape(false, IGNORE)).isEqualTo(new ScrapeReport(1, 0, 1, 0));

        AldiPriceSnapshotStore.Snapshot latest = snapshots.readLatest();
        assertThat(latest.generatedAt()).isEqualTo("2026-01-01T00:00:00.000000001Z");
        assertThat(latest.pages()).singleElement()
                .satisfies(page -> assertThat(page.html()).isEqualTo("<html>product 1</html>"));
        assertThat(countSnapshotFiles()).isEqualTo(2);
        server.verify(1, getRequestedFor(urlEqualTo("/product/1")));
    }

    @Test
    void failedFetchStillWritesPagesSuccessfullyFetchedInThatRun() {
        stubFor(get(urlEqualTo("/robots.txt")).willReturn(aResponse().withStatus(404)));
        stubFor(get(urlEqualTo("/sitemap_products.xml")).willReturn(aResponse()
                .withBody("""
                        <?xml version="1.0" encoding="UTF-8"?>
                        <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                          <url><loc>%s/product/1</loc></url>
                          <url><loc>%s/product/2</loc></url>
                        </urlset>
                        """.formatted(server.baseUrl(), server.baseUrl()))));
        stubFor(get(urlEqualTo("/product/1")).willReturn(aResponse().withBody("<html>saved</html>")));
        stubFor(get(urlEqualTo("/product/2")).willReturn(aResponse().withStatus(400)));

        assertThatThrownBy(() -> scraper.scrape(true, IGNORE))
                .hasMessageContaining("HTTP 400");

        assertThat(snapshots.readLatest().pages()).singleElement()
                .satisfies(page -> assertThat(page.html()).isEqualTo("<html>saved</html>"));
        assertThat(snapshots.readLatest().coverage().failed()).isEqualTo(1);
    }

    @Test
    @Timeout(30)
    void firstProductFailureCancelsRequestsWaitingInTheGate() throws IOException {
        // Ohne Wanduhr-Timing: Produkt 1 passiert das Gate als Erstes, alle anderen Produkte warten im Gate, und der
        // 403 von Produkt 1 wird erst sichtbar, wenn mindestens eine Anfrage dort wartet.
        // Der Test setzt zwei Details voraus: Das Gate läuft auf demselben Thread wie HttpRequester.get (sonst sieht
        // der Sleeper die URI im ThreadLocal nicht), und bei fester Uhr ruft das Gate den Sleeper für jede Anfrage auf.
        // Fällt eines davon weg, wird der Test rot; hängen bleibt er dank der Timeouts nicht.
        URI failingProduct = URI.create(server.baseUrl() + "/product/1");
        ThreadLocal<URI> requestedUri = new ThreadLocal<>();
        CountDownLatch failingProductPassedGate = new CountDownLatch(1);
        CountDownLatch gateWaitStarted = new CountDownLatch(1);
        // Wird nie heruntergezählt: Nur der Interrupt durch den Abbruch beendet das Warten vor dem Fallback.
        CountDownLatch neverReleased = new CountDownLatch(1);
        RequestGate blockingGate = new RequestGate(clock, duration -> {
            URI uri = requestedUri.get();
            if (uri == null || !uri.getPath().startsWith("/product/")) {
                return;
            }
            if (uri.equals(failingProduct)) {
                failingProductPassedGate.countDown();
                return;
            }
            gateWaitStarted.countDown();
            // Nur der Abbruch beendet diese Wartezeit vorzeitig; ohne ihn lässt das Gate die Anfrage nach Ablauf
            // durch, und die Prüfung auf /product/2 bis /product/5 schlägt fehl.
            neverReleased.await(2, TimeUnit.SECONDS);
        }, Duration.ofMillis(50));
        ScrapeProperties properties = new ScrapeProperties(
                100, 4, 0, server.baseUrl(), "/sitemap_products.xml");
        HttpRequester requester = new HttpRequester(http, clock, duration -> { }, blockingGate, properties) {
            @Override
            public HttpResponse<String> get(URI uri) throws IOException, InterruptedException {
                requestedUri.set(uri);
                try {
                    boolean otherProduct = uri.getPath().startsWith("/product/") && !uri.equals(failingProduct);
                    if (otherProduct) {
                        failingProductPassedGate.await(10, TimeUnit.SECONDS);
                    }
                    HttpResponse<String> response = super.get(uri);
                    if (uri.equals(failingProduct)) {
                        gateWaitStarted.await(10, TimeUnit.SECONDS);
                    }
                    return response;
                } finally {
                    requestedUri.remove();
                }
            }
        };
        scraper = new AldiPriceScraper(requester, pageRepository, properties, clock, http, snapshots);
        stubFor(get(urlEqualTo("/robots.txt")).willReturn(aResponse().withStatus(404)));
        stubFor(get(urlEqualTo("/sitemap_products.xml")).willReturn(aResponse()
                .withBody("""
                        <?xml version="1.0" encoding="UTF-8"?>
                        <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                          <url><loc>%s/product/1</loc></url>
                          <url><loc>%s/product/2</loc></url>
                          <url><loc>%s/product/3</loc></url>
                          <url><loc>%s/product/4</loc></url>
                          <url><loc>%s/product/5</loc></url>
                        </urlset>
                        """.formatted(server.baseUrl(), server.baseUrl(), server.baseUrl(),
                        server.baseUrl(), server.baseUrl()))));
        stubFor(get(urlEqualTo("/product/1")).willReturn(aResponse().withStatus(403)));
        for (int product = 2; product <= 5; product++) {
            stubFor(get(urlEqualTo("/product/" + product)).willReturn(aResponse().withBody("ok")));
        }
        snapshots.write(List.of(new AldiPriceSnapshotStore.SnapshotPage(
                        server.baseUrl() + "/product/5", null, "2026-01-01T00:00:00Z", "previous")),
                List.of(server.baseUrl() + "/product/5"), new ScrapeReport(1, 1, 0, 0));

        assertThatThrownBy(() -> scraper.scrape(true, IGNORE)).hasMessageContaining("HTTP 403");

        assertThat(gateWaitStarted.getCount()).isZero();
        server.verify(0, getRequestedFor(urlMatching("/product/[2-5]")));
        assertThat(snapshots.readLatest().pages())
                .extracting(AldiPriceSnapshotStore.SnapshotPage::url)
                .contains(server.baseUrl() + "/product/5");
    }

    @Test
    void interruptionCancelsPendingRequestsAndStillWritesSnapshot() throws Exception {
        CountDownLatch gateWaitStarted = new CountDownLatch(1);
        RequestGate slowGate = new RequestGate(clock, duration -> {
            if (Thread.currentThread().isVirtual()) {
                gateWaitStarted.countDown();
            }
            Thread.sleep(duration.toMillis());
        }, Duration.ofSeconds(2));
        scraper = createScraper(100, slowGate);
        stubFor(get(urlEqualTo("/robots.txt")).willReturn(aResponse().withStatus(404)));
        stubFor(get(urlEqualTo("/sitemap_products.xml")).willReturn(aResponse()
                .withBody("""
                        <?xml version="1.0" encoding="UTF-8"?>
                        <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                          <url><loc>%s/product/1</loc></url>
                          <url><loc>%s/product/2</loc></url>
                        </urlset>
                        """.formatted(server.baseUrl(), server.baseUrl()))));
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean interruptRestored = new AtomicBoolean();
        Thread scrapeThread = Thread.ofPlatform().start(() -> {
            try {
                scraper.scrape(true, IGNORE);
            } catch (Throwable exception) {
                failure.set(exception);
                interruptRestored.set(Thread.currentThread().isInterrupted());
            }
        });

        assertThat(gateWaitStarted.await(5, TimeUnit.SECONDS)).isTrue();
        scrapeThread.interrupt();
        scrapeThread.join(5000);

        assertThat(scrapeThread.isAlive()).isFalse();
        assertThat(failure.get()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("unterbrochen");
        assertThat(interruptRestored).isTrue();
        assertThat(snapshots.readLatest().sitemapUrls()).contains(server.baseUrl() + "/product/1");
    }

    @Test
    void fullFetchLoadsUnchangedPagesAgain() {
        stubFor(get(urlEqualTo("/robots.txt")).willReturn(aResponse()
                .withBody("User-agent: *\nAllow: /\n")));
        stubFor(get(urlEqualTo("/sitemap_products.xml")).willReturn(aResponse()
                .withBody("""
                        <?xml version="1.0" encoding="UTF-8"?>
                        <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                          <url><loc>%s/product/1</loc><lastmod>2026-01-01T00:00:00Z</lastmod></url>
                        </urlset>
                        """.formatted(server.baseUrl()))));
        stubFor(get(urlEqualTo("/product/1")).willReturn(aResponse().withStatus(200)));
        pages.put(URI.create(server.baseUrl() + "/product/1"), new ScrapedPage(
                URI.create(server.baseUrl() + "/product/1"),
                Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-01T00:00:00Z")));

        assertThat(scraper.scrape(true, IGNORE).fetched()).isEqualTo(1);
        server.verify(1, getRequestedFor(urlEqualTo("/product/1")));
    }

    @Test
    void skipsMissingProductsWithoutAbortingTheRun() {
        stubFor(get(urlEqualTo("/robots.txt")).willReturn(aResponse()
                .withBody("User-agent: *\nAllow: /\n")));
        stubFor(get(urlEqualTo("/sitemap_products.xml")).willReturn(aResponse()
                .withBody("""
                        <?xml version="1.0" encoding="UTF-8"?>
                        <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                          <url><loc>%s/product/1</loc></url>
                          <url><loc>%s/product/2</loc></url>
                        </urlset>
                        """.formatted(server.baseUrl(), server.baseUrl()))));
        stubFor(get(urlEqualTo("/product/1")).willReturn(aResponse().withStatus(404)));
        stubFor(get(urlEqualTo("/product/2")).willReturn(aResponse().withStatus(200)));

        assertThat(scraper.scrape(false, IGNORE)).isEqualTo(
                new ScrapeReport(2, 1, 0, 1));
    }

    private AldiPriceScraper createScraper(int maxProducts) {
        return createScraper(maxProducts, gate);
    }

    private AldiPriceScraper createScraper(int maxProducts, RequestGate requestGate) {
        ScrapeProperties properties = new ScrapeProperties(
                maxProducts, 4, 0, server.baseUrl(), "/sitemap_products.xml");
        HttpRequester requester = new HttpRequester(http, clock, duration -> { }, requestGate, properties);
        return new AldiPriceScraper(requester, pageRepository, properties, clock, http, snapshots);
    }

    private String readSnapshotJson() throws IOException {
        Path snapshotFile = snapshotDir.resolve("aldi-prices-20260101T000000.000000000Z.json.gz");
        try (GZIPInputStream input = new GZIPInputStream(Files.newInputStream(snapshotFile))) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private long countSnapshotFiles() throws IOException {
        try (var files = Files.list(snapshotDir)) {
            return files.filter(path -> path.getFileName().toString().endsWith(".json.gz")).count();
        }
    }

    private final class InMemoryPages implements ScrapedPageRepository {
        @Override
        public Optional<ScrapedPage> findByUrl(URI url) {
            return Optional.ofNullable(pages.get(url));
        }

        @Override
        public void save(ScrapedPage page) {
            pages.put(page.url(), page);
        }

        @Override
        public Optional<Long> boundProductId(URI url) {
            return Optional.empty();
        }

        @Override
        public void bind(URI url, long productId, Instant fetchedAt) {
            throw new UnsupportedOperationException();
        }
    }
}
