package de.foodplanner.infrastructure;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import crawlercommons.robots.BaseRobotRules;
import crawlercommons.robots.SimpleRobotRulesParser;
import crawlercommons.sitemaps.AbstractSiteMap;
import crawlercommons.sitemaps.SiteMap;
import crawlercommons.sitemaps.SiteMapParser;
import crawlercommons.sitemaps.SiteMapURL;
import de.foodplanner.application.PriceScraper;
import de.foodplanner.application.ScrapedPage;
import de.foodplanner.application.ScrapedPageRepository;
import de.foodplanner.application.ScrapedProductPage;
import de.foodplanner.infrastructure.aldi.AldiProductParser;

@Component
@ConditionalOnProperty(name = "ingestion.enabled", havingValue = "true")
public class AldiPriceScraper implements PriceScraper {

    private static final Logger LOG = LoggerFactory.getLogger(AldiPriceScraper.class);

    private final HttpRequester requester;
    private final ScrapedPageRepository pages;
    private final ScrapeProperties properties;
    private final Clock clock;
    private final HttpProperties httpProperties;
    private final AldiPriceSnapshotStore snapshots;
    private final AldiProductParser parser = new AldiProductParser();

    public AldiPriceScraper(HttpRequester requester, ScrapedPageRepository pages,
            ScrapeProperties properties, Clock clock, HttpProperties httpProperties,
            AldiPriceSnapshotStore snapshots) {
        this.requester = requester;
        this.pages = pages;
        this.properties = properties;
        this.clock = clock;
        this.httpProperties = httpProperties;
        this.snapshots = snapshots;
    }

    @Override
    public ScrapeReport scrape(boolean full, Consumer<ScrapedProductPage> sink) {
        URI sitemapUri = properties.sitemapUri();
        URI robotsUri = properties.baseUri().resolve("/robots.txt");

        try {
            BaseRobotRules rules = readRules(robotsUri);
            ensureAllowed(rules, sitemapUri);
            HttpResponse<String> sitemapResponse = requester.get(sitemapUri);
            requireSuccess(sitemapUri, sitemapResponse);
            List<SiteMapURL> sitemapEntries = List.copyOf(readEntries(sitemapUri, sitemapResponse.body()));
            List<String> sitemapUrls = sitemapEntries.stream()
                    .map(entry -> entry.getUrl().toString())
                    .toList();
            List<SiteMapURL> entries = sitemapEntries.stream()
                    .limit(properties.aldiMaxProducts())
                    .toList();
            Optional<AldiPriceSnapshotStore.StoredSnapshot> previousSnapshot =
                    snapshots.readLatestSnapshotIfPresent();
            Map<String, AldiPriceSnapshotStore.SnapshotPage> previousPages = new LinkedHashMap<>();
            previousSnapshot.map(AldiPriceSnapshotStore.StoredSnapshot::snapshot).ifPresent(snapshot -> snapshot.pages()
                    .forEach(page -> previousPages.put(page.url(), page)));
            Set<String> consideredUrls = entries.stream()
                    .map(entry -> entry.getUrl().toString())
                    .collect(Collectors.toSet());
            Map<String, AldiPriceSnapshotStore.SnapshotPage> snapshotPages = new LinkedHashMap<>();
            previousPages.forEach((url, page) -> {
                if (consideredUrls.contains(url)) {
                    snapshotPages.put(url, page);
                }
            });
            int skipped = 0;
            List<FetchEntry> toFetch = new ArrayList<>();
            for (SiteMapURL entry : entries) {
                URI productUri = URI.create(entry.getUrl().toString());
                ensureAllowed(rules, productUri);
                Instant lastModified = entry.getLastModified() == null
                        ? null : entry.getLastModified().toInstant();
                if (!full && pages.findByUrl(productUri)
                        .map(previous -> {
                            AldiPriceSnapshotStore.SnapshotPage snapshotPage =
                                    snapshotPages.get(productUri.toString());
                            return snapshotPage != null && lastModified != null
                                    && Objects.equals(snapshotPage.lastModified(), lastModified.toString())
                                    && Objects.equals(previous.lastModified(), lastModified);
                        })
                        .orElse(false)) {
                    skipped++;
                    continue;
                }
                toFetch.add(new FetchEntry(productUri, lastModified));
            }
            int fetched = 0;
            int failed = 0;
            ExecutionException fetchFailure = null;
            InterruptedException fetchInterruption = null;
            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Future<AldiPriceSnapshotStore.SnapshotPage>> futures = toFetch.stream()
                        .map(entry -> executor.submit((Callable<AldiPriceSnapshotStore.SnapshotPage>) () -> {
                            return fetchAndSave(entry, snapshotPages, sink);
                        }))
                        .toList();
                for (int index = 0; index < futures.size(); index++) {
                    AldiPriceSnapshotStore.SnapshotPage page = null;
                    boolean taskFailed = false;
                    try {
                        page = futures.get(index).get();
                    } catch (InterruptedException exception) {
                        fetchInterruption = exception;
                        cancelRemaining(futures);
                        break;
                    } catch (ExecutionException exception) {
                        failed++;
                        taskFailed = true;
                        if (fetchFailure == null) {
                            fetchFailure = exception;
                            cancelRemaining(futures);
                        }
                    } catch (CancellationException exception) {
                        failed++;
                        taskFailed = true;
                    }
                    if (taskFailed) {
                        continue;
                    }
                    if (page != null) {
                        fetched++;
                    } else {
                        failed++;
                        synchronized (snapshotPages) {
                            snapshotPages.remove(toFetch.get(index).url().toString());
                        }
                    }
                }
            } finally {
                snapshots.write(List.copyOf(snapshotPages.values()), sitemapUrls,
                        new ScrapeReport(entries.size(), fetched, skipped, failed));
            }
            if (fetchInterruption != null) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Aldi-Abruf wurde unterbrochen", fetchInterruption);
            }
            if (fetchFailure != null) {
                throw fetchFailure;
            }
            return new ScrapeReport(entries.size(), fetched, skipped, failed);
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof IOException ioException) {
                throw new UncheckedIOException("Aldi-Abruf fehlgeschlagen: " + ioException.getMessage(), ioException);
            }
            if (exception.getCause() instanceof InterruptedException interruptedException) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Aldi-Abruf wurde unterbrochen", interruptedException);
            }
            if (exception.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException("Aldi-Abruf fehlgeschlagen", exception.getCause());
        } catch (IOException exception) {
            throw new UncheckedIOException("Aldi-Abruf fehlgeschlagen: " + exception.getMessage(), exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Aldi-Abruf wurde unterbrochen", exception);
        }
    }

    @Override
    public PriceScraper.SnapshotReport scrapeFromLatestSnapshot(Consumer<ScrapedProductPage> sink) {
        AldiPriceSnapshotStore.StoredSnapshot storedSnapshot = snapshots.readLatestSnapshot();
        AldiPriceSnapshotStore.Snapshot snapshot = storedSnapshot.snapshot();
        for (AldiPriceSnapshotStore.SnapshotPage page : snapshot.pages()) {
            if (deliver(URI.create(page.url()), page.html(), Instant.parse(page.fetchedAt()), sink)) {
                pages.save(new ScrapedPage(URI.create(page.url()),
                        page.lastModified() == null ? null : Instant.parse(page.lastModified()),
                        Instant.parse(page.fetchedAt())));
            }
        }
        return new PriceScraper.SnapshotReport(storedSnapshot.fileName(), snapshot.generatedAt(),
                snapshot.pages().size());
    }

    private static void cancelRemaining(List<? extends Future<?>> futures) {
        futures.forEach(future -> future.cancel(true));
    }

    private AldiPriceSnapshotStore.SnapshotPage fetchAndSave(
            FetchEntry entry, Map<String, AldiPriceSnapshotStore.SnapshotPage> snapshotPages,
            Consumer<ScrapedProductPage> sink)
            throws IOException, InterruptedException {
        HttpResponse<String> productResponse = requester.get(entry.url());
        if (productResponse.statusCode() == 404 || productResponse.statusCode() == 410) {
            return null;
        }
        requireSuccess(entry.url(), productResponse);
        Instant fetchedAt = clock.instant();
        AldiPriceSnapshotStore.SnapshotPage snapshotPage = new AldiPriceSnapshotStore.SnapshotPage(
                entry.url().toString(),
                entry.lastModified() == null ? null : entry.lastModified().toString(),
                fetchedAt.toString(), productResponse.body());
        synchronized (snapshotPages) {
            snapshotPages.put(snapshotPage.url(), snapshotPage);
        }
        if (deliver(entry.url(), productResponse.body(), fetchedAt, sink)) {
            pages.save(new ScrapedPage(entry.url(), entry.lastModified(), fetchedAt));
        }
        return snapshotPage;
    }

    /**
     * Liest die Seite aus und gibt sie weiter; eine Seite ohne ld+json-{@code Product} wird übergangen.
     *
     * <p>Läuft vor {@code pages.save}: Erst wenn die Zeile geschrieben ist, gilt die Seite als erledigt. Scheitert das
     * Schreiben, wird der Fehler geloggt und der Lauf geht weiter, ohne andere Seiten mitzureißen. Die Seite wird dann
     * nicht gespeichert, ihr {@code lastmod} rückt also nicht vor, und der nächste inkrementelle Lauf lädt sie erneut.
     *
     * @return ob die Seite erledigt ist
     */
    private boolean deliver(URI pageUrl, String html, Instant fetchedAt, Consumer<ScrapedProductPage> sink) {
        try {
            parser.parse(html, pageUrl.toString())
                    .ifPresent(product -> sink.accept(new ScrapedProductPage(pageUrl, product, fetchedAt)));
            return true;
        } catch (RuntimeException exception) {
            LOG.warn("Aldi-Seite {} konnte nicht geschrieben werden; sie wird beim nächsten Lauf erneut geladen",
                    pageUrl, exception);
            return false;
        }
    }

    private record FetchEntry(URI url, Instant lastModified) {
    }

    private BaseRobotRules readRules(URI robotsUri) throws IOException, InterruptedException {
        HttpResponse<String> response = requester.get(robotsUri);
        if (response.statusCode() >= 400 && response.statusCode() < 500
                && response.statusCode() != 429) {
            return new SimpleRobotRulesParser().parseContent(
                    robotsUri.toString(), new byte[0], "text/plain", httpProperties.userAgent());
        }
        requireSuccess(robotsUri, response);
        return new SimpleRobotRulesParser().parseContent(
                robotsUri.toString(), response.body().getBytes(StandardCharsets.UTF_8),
                "text/plain", httpProperties.userAgent());
    }

    private static void ensureAllowed(BaseRobotRules rules, URI target) {
        if (!rules.isAllowed(target.toString())) {
            throw new IllegalStateException("robots.txt verbietet den Abruf von " + target);
        }
    }

    private static Collection<SiteMapURL> readEntries(URI sitemapUri, String body) throws IOException {
        AbstractSiteMap parsed;
        try {
            parsed = new SiteMapParser().parseSiteMap(
                    body.getBytes(StandardCharsets.UTF_8), sitemapUri.toURL());
        } catch (crawlercommons.sitemaps.UnknownFormatException exception) {
            throw new IllegalStateException("Ungültiges Sitemap-Format: " + sitemapUri, exception);
        }
        if (!(parsed instanceof SiteMap siteMap)) {
            throw new IllegalStateException("Die Sitemap ist ein Sitemap-Index; Produkt-Sitemaps werden nicht rekursiv geladen");
        }
        return siteMap.getSiteMapUrls();
    }

    private static void requireSuccess(URI uri, HttpResponse<?> response) {
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("HTTP " + response.statusCode() + " beim Abruf von " + uri);
        }
    }
}
