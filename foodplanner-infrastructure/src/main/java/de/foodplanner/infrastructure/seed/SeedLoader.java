package de.foodplanner.infrastructure.seed;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Befüllt einen leeren Katalog aus {@code data/seed/products.json} (§6.4, §9.1). Fehlt die Datei, bleibt der Katalog
 * leer und die API startet trotzdem. Eine unlesbare oder ungültige Datei bricht den Start ab. Ist der Katalog nicht
 * leer, schreibt der Loader nichts. Sonst schreibt er alle Produkte in einer Transaktion, halb geladene Seeds gibt es
 * nicht.
 */
@Component
public class SeedLoader {

    private static final Logger log = LoggerFactory.getLogger(SeedLoader.class);

    private static final Set<String> UNITS = Set.of("G", "ML");

    /**
     * Eigener Mapper statt einer Bean: Die Ingestion hat keine Jackson-Autokonfiguration. Strenges Parsing, damit
     * Tippfehler im Seed auffallen.
     */
    private final ObjectMapper mapper = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public SeedLoader(JdbcTemplate jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    public void load(Path file) {
        if (!Files.exists(file)) {
            log.warn("Seed-Datei nicht gefunden: {} – Katalog bleibt leer", file);
            return;
        }
        SeedFile seed = read(file);
        if (seed.version() != 1) {
            throw new IllegalStateException(
                    "Seed-Version " + seed.version() + " wird nicht unterstützt (erwartet: 1): " + file);
        }
        if (seed.products() == null) {
            throw new IllegalStateException("Seed-Datei ohne \"products\": " + file);
        }
        seed.products().forEach(SeedLoader::validate); // alles prüfen, bevor etwas geschrieben wird

        tx.executeWithoutResult(status -> {
            if (!catalogEmpty()) {
                log.info("Katalog ist nicht leer – Seed wird nicht geladen");
                return;
            }
            seed.products().forEach(this::insert);
            log.info("Seed geladen: {} Produkte", seed.products().size());
        });
    }

    private SeedFile read(Path file) {
        try {
            return mapper.readValue(file.toFile(), SeedFile.class);
        } catch (JacksonException e) {
            throw new IllegalStateException("Seed-Datei nicht lesbar: " + file, e);
        }
    }

    private static void validate(SeedProduct p) {
        String expected = p.aldiSku() != null ? "aldi:" + p.aldiSku()
                : p.offCode() != null ? "off:" + p.offCode()
                : null;
        if (expected == null || !expected.equals(p.productKey())) {
            throw new IllegalStateException("productKey passt nicht zu aldiSku/offCode: " + p.productKey());
        }
        if (!UNITS.contains(p.unit())) {
            throw new IllegalStateException("unit muss G oder ML sein, ist " + p.unit() + ": " + p.productKey());
        }
        long nutrients = Stream.of(p.kcal100g(), p.protein100g(), p.fat100g(), p.carbs100g())
                .filter(Objects::nonNull)
                .count();
        if (nutrients != 0 && nutrients != 4) {
            throw new IllegalStateException("Nährwerte nur komplett oder gar nicht: " + p.productKey());
        }
        if (p.prices() == null) {
            throw new IllegalStateException("Produkt ohne \"prices\": " + p.productKey());
        }
        if (isBlank(p.name()) || isBlank(p.source())) {
            throw new IllegalStateException("name und source sind Pflicht: " + p.productKey());
        }
        for (SeedPrice price : p.prices()) {
            if (price.scrapedAt() == null || isBlank(price.sourceName())) {
                throw new IllegalStateException("Preis ohne scrapedAt oder sourceName: " + p.productKey());
            }
        }
        long current = p.prices().stream().filter(SeedPrice::isCurrent).count();
        if (current != 1) {
            throw new IllegalStateException("Genau ein aktueller Preis erwartet: " + p.productKey());
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private boolean catalogEmpty() {
        Long count = jdbc.queryForObject("SELECT count(*) FROM product", Long.class);
        return count == null || count == 0;
    }

    private void insert(SeedProduct p) {
        Long id = jdbc.queryForObject("""
                        INSERT INTO product (aldi_sku, off_code, name, brand, category,
                                             package_grams, unit, kcal100, protein100, fat100, carbs100, source)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        RETURNING id
                        """, Long.class,
                p.aldiSku(), p.offCode(), p.name(), p.brand(), p.category(),
                p.packageGrams(), p.unit(), p.kcal100g(), p.protein100g(), p.fat100g(), p.carbs100g(), p.source());

        for (SeedPrice price : p.prices()) {
            jdbc.update("""
                            INSERT INTO price (product_id, price_cents, source_name, scraped_at, is_current)
                            VALUES (?, ?, ?, ?, ?)
                            """,
                    id, price.priceCents(), price.sourceName(), Timestamp.from(price.scrapedAt()), price.isCurrent());
        }
        if (p.aldiUrl() != null) {
            // Ohne scraped_page fehlt der Aldi-Link auf der Produktseite (#21 liest ihn von dort).
            Instant fetchedAt = p.prices().stream().filter(SeedPrice::isCurrent)
                    .findFirst().orElseThrow().scrapedAt();
            jdbc.update("INSERT INTO scraped_page (product_id, url, fetched_at) VALUES (?, ?, ?)",
                    id, p.aldiUrl(), Timestamp.from(fetchedAt));
        }
    }
}
