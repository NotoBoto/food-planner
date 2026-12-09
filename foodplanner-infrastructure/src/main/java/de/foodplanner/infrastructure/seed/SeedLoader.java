package de.foodplanner.infrastructure.seed;

import org.springframework.jdbc.core.JdbcTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

import tools.jackson.core.JacksonException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;

@Component
public class SeedLoader {

    private static final Logger log = LoggerFactory.getLogger(SeedLoader.class);

    private final ObjectMapper mapper;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public SeedLoader(ObjectMapper mapper, JdbcTemplate jdbc, TransactionTemplate tx) {
        // Kopie mit strengem Parsing: Tippfehler im Seed sollen auffallen
        this.mapper = mapper.rebuild()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();        this.jdbc = jdbc;
        this.tx = tx;
    }

    public void load(Path file) {
        if (!Files.exists(file)) {
            log.warn("Seed-Datei nicht gefunden: {} – Katalog bleibt leer", file);
            return;
        }
        SeedFile seed = read(file);
        if (seed.version() != 1) {
            throw new IllegalStateException("Seed-Version " + seed.version() + " wird nicht unterstützt (erwartet: 1)");
        }
        seed.products().forEach(SeedLoader::validate);   // alles prüfen, bevor etwas geschrieben wird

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
        Double[] n = { p.kcal100g(), p.protein100g(), p.fat100g(), p.carbs100g() };
        long gesetzt = Arrays.stream(n).filter(Objects::nonNull).count();
        if (gesetzt != 0 && gesetzt != 4) {
            throw new IllegalStateException("Nährwerte nur komplett oder gar nicht: " + p.productKey());
        }
        long aktuell = p.prices().stream().filter(SeedPrice::isCurrent).count();
        if (aktuell != 1) {
            throw new IllegalStateException("Genau ein aktueller Preis erwartet: " + p.productKey());
        }
    }

    private boolean catalogEmpty() {
        long count = Objects.requireNonNullElse(
                jdbc.queryForObject("select count(*) from product", Long.class),
                0L
        );

        return count == 0;
    }

    private void insert(SeedProduct p) {
        Long id = jdbc.queryForObject("""
        insert into product (aldi_sku, off_code, name, brand, category,
                             package_grams, unit, kcal100, protein100, fat100, carbs100, source)
        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning id
        """, Long.class,
                p.aldiSku(), p.offCode(), p.name(), p.brand(), p.category(),
                p.packageGrams(), p.unit(), p.kcal100g(), p.protein100g(), p.fat100g(), p.carbs100g(), p.source());

        for (SeedPrice pr : p.prices()) {
            jdbc.update("""
                    insert into price (product_id, price_cents, source_name, scraped_at, is_current)
                    values (?, ?, ?, ?, ?)
                    """, id, pr.priceCents(), pr.sourceName(), Timestamp.from(pr.scrapedAt()), pr.isCurrent());
        }
        if (p.aldiUrl() != null) {
            Instant fetchedAt = p.prices().stream().filter(SeedPrice::isCurrent)
                    .findFirst().orElseThrow().scrapedAt();
            jdbc.update("insert into scraped_page (product_id, url, fetched_at) values (?, ?, ?)",
                    id, p.aldiUrl(), Timestamp.from(fetchedAt));
        }
    }
}
