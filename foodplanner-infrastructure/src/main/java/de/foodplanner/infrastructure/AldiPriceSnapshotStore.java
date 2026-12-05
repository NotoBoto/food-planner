package de.foodplanner.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import de.foodplanner.application.PriceScraper.ScrapeReport;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@Component
@ConditionalOnProperty(name = "ingestion.enabled", havingValue = "true")
public class AldiPriceSnapshotStore {

    private static final DateTimeFormatter FILE_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss.SSSSSSSSS'Z'").withZone(ZoneOffset.UTC);
    private static final String SNAPSHOT_PATTERN =
            "aldi-prices-[0-9]{8}T[0-9]{6}\\.[0-9]{9}Z\\.json(?:\\.gz)?";

    private final Path directory;
    private final Clock clock;
    private final ObjectMapper mapper = JsonMapper.builder().build();

    @Autowired
    public AldiPriceSnapshotStore(Clock clock,
            @Value("${ingestion.snapshot-directory:data/snapshots}") String directory) {
        this(Path.of(directory), clock);
    }

    public AldiPriceSnapshotStore(Path directory, Clock clock) {
        this.directory = directory;
        this.clock = clock;
    }

    public synchronized Path write(
            List<SnapshotPage> pages, List<String> sitemapUrls, ScrapeReport report) {
        try {
            Files.createDirectories(directory);
            Instant generatedAt = nextGeneratedAt();
            Snapshot snapshot = new Snapshot(generatedAt.toString(), pages, sitemapUrls,
                    new Coverage(report.considered(), report.fetched(), report.skipped(), report.failed()));
            Path file = directory.resolve(fileName(generatedAt));
            Path temporaryFile = Files.createTempFile(directory, "aldi-prices-", ".tmp");
            try {
                try (OutputStream output = new GZIPOutputStream(Files.newOutputStream(temporaryFile))) {
                    mapper.writeValue(output, snapshot);
                }
                try {
                    Files.move(temporaryFile, file, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException exception) {
                    throw new IOException("Dateisystem unterstützt kein atomares Snapshot-Umbenennen", exception);
                }
                return file;
            } finally {
                Files.deleteIfExists(temporaryFile);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Aldi-Snapshot konnte nicht geschrieben werden: "
                    + directory.toAbsolutePath().normalize(), exception);
        }
    }

    public Snapshot readLatest() {
        return readLatestSnapshot().snapshot();
    }

    public StoredSnapshot readLatestSnapshot() {
        return readLatestSnapshotIfPresent().orElseThrow(this::missingSnapshot);
    }

    public Optional<StoredSnapshot> readLatestSnapshotIfPresent() {
        if (!Files.isDirectory(directory)) {
            return Optional.empty();
        }
        try (Stream<Path> files = Files.list(directory)) {
            Optional<Path> latest = files
                    .filter(path -> path.getFileName().toString().matches(SNAPSHOT_PATTERN))
                    .max(Comparator.comparing(path -> path.getFileName().toString()));
            if (latest.isEmpty()) {
                return Optional.empty();
            }
            try (InputStream input = openSnapshot(latest.get())) {
                return Optional.of(new StoredSnapshot(latest.get().getFileName().toString(),
                        mapper.readValue(input, Snapshot.class)));
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Aldi-Snapshot konnte nicht gelesen werden: "
                    + directory.toAbsolutePath().normalize(), exception);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Aldi-Snapshot ist ungültig: "
                    + directory.toAbsolutePath().normalize(), exception);
        }
    }

    private Instant nextGeneratedAt() throws IOException {
        Instant generatedAt = clock.instant();
        Optional<Path> latest = latestSnapshotPath();
        if (latest.isPresent()) {
            String name = latest.get().getFileName().toString();
            Instant latestTime = Instant.from(FILE_TIMESTAMP.parse(name.substring(
                    "aldi-prices-".length(), name.length() - (name.endsWith(".json.gz") ? 8 : 5))));
            if (!generatedAt.isAfter(latestTime)) {
                generatedAt = latestTime.plusNanos(1);
            }
        }
        return generatedAt;
    }

    private Optional<Path> latestSnapshotPath() throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(path -> path.getFileName().toString().matches(SNAPSHOT_PATTERN))
                    .max(Comparator.comparing(path -> path.getFileName().toString()));
        }
    }

    private static String fileName(Instant generatedAt) {
        return "aldi-prices-" + FILE_TIMESTAMP.format(generatedAt) + ".json.gz";
    }

    private static InputStream openSnapshot(Path path) throws IOException {
        InputStream input = Files.newInputStream(path);
        if (path.getFileName().toString().endsWith(".gz")) {
            return new GZIPInputStream(input);
        }
        return input;
    }

    private IllegalStateException missingSnapshot() {
        return new IllegalStateException("Kein Aldi-Snapshot unter "
                + directory.toAbsolutePath().normalize() + " gefunden. Bitte einmal mit --fetch ausführen.");
    }

    public record Snapshot(String generatedAt, List<SnapshotPage> pages, List<String> sitemapUrls,
            Coverage coverage) {
        public Snapshot {
            pages = List.copyOf(pages);
            sitemapUrls = List.copyOf(sitemapUrls);
        }
    }

    public record StoredSnapshot(String fileName, Snapshot snapshot) {
    }

    public record SnapshotPage(String url, String lastModified, String fetchedAt, String html) {
    }

    public record Coverage(int considered, int fetched, int skipped, int failed) {
    }
}
