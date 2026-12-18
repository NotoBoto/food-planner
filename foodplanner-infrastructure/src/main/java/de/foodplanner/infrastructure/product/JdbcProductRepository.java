package de.foodplanner.infrastructure.product;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import de.foodplanner.application.port.CatalogInfo;
import de.foodplanner.application.port.NewAldiProduct;
import de.foodplanner.application.port.PriceHistoryEntry;
import de.foodplanner.application.port.ProductDetail;
import de.foodplanner.application.port.ProductRepository;
import de.foodplanner.application.port.ShoppingListProduct;
import de.foodplanner.domain.product.ProductKey;

/**
 * {@link ProductRepository} über {@link JdbcClient} mit handgeschriebenem SQL (§4.1).
 *
 * <p>Detail und Sammelabruf nutzen {@link VisibleProducts} bewusst nicht: Sie filtern nicht auf einen aktuellen Preis
 * (§5.1). Beide laufen mit genau zwei Abfragen, unabhängig von der Zahl der Produkte: eine für die Produkte, eine für
 * deren Preise.
 */
@Repository
class JdbcProductRepository implements ProductRepository {

    private final JdbcClient jdbc;

    JdbcProductRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public CatalogInfo catalogInfo() {
        // count(*) zählt jedes Produkt einmal: höchstens ein aktueller Preis je Produkt (price_one_current_per_product).
        // Auf einer leeren Menge liefern count/max genau eine Zeile mit 0 und NULL.
        return jdbc.sql("SELECT count(*) AS product_count, max(cp.scraped_at) AS last_scraped_at FROM "
                        + VisibleProducts.FROM)
                .query((rs, rowNum) -> {
                    OffsetDateTime lastScrapedAt = rs.getObject("last_scraped_at", OffsetDateTime.class);
                    return new CatalogInfo(rs.getLong("product_count"),
                            lastScrapedAt == null ? null : lastScrapedAt.toInstant());
                })
                .single();
    }

    @Override
    public List<String> categories() {
        // Deutsche Sortierung unabhängig von der Datenbank-Collation: unter einer C-Locale stünde „Äpfel“ hinter „Zucker“.
        // Bei DISTINCT muss die Sortierung im SELECT stehen; de-x-icu ist deterministisch, DISTINCT bleibt also gleich.
        return jdbc.sql("SELECT DISTINCT p.category COLLATE \"de-x-icu\" AS category FROM " + VisibleProducts.FROM
                        + " WHERE p.category IS NOT NULL ORDER BY category")
                .query(String.class)
                .list();
    }

    /**
     * Ein Produkt mit aktuellem Preis (oder {@code NULL}) und der URL der zuletzt abgerufenen Aldi-Seite, die an das
     * Produkt gebunden ist (§6.1). Der Unterabfrage hilft {@code scraped_page_product_id_idx}.
     */
    private static final String DETAIL_SELECT = """
            SELECT p.id, p.aldi_sku, p.off_code, p.name, p.brand, p.category, p.package_grams, p.unit,
                   cp.price_cents, p.protein100, p.fat100, p.carbs100, p.kcal100, p.source,
                   (SELECT sp.url FROM scraped_page sp WHERE sp.product_id = p.id
                     ORDER BY sp.fetched_at DESC, sp.id DESC LIMIT 1) AS aldi_url
            FROM product p
            LEFT JOIN price cp ON cp.product_id = p.id AND cp.is_current
            """;

    @Override
    public Optional<ProductDetail> detail(long id) {
        List<ProductDetails.Row> rows = jdbc.sql(DETAIL_SELECT + "WHERE p.id = ?")
                .param(id)
                .query(ProductDetails.ROW)
                .list();
        return withPriceHistory(rows).stream().findFirst();
    }

    @Override
    public List<ProductDetail> details(Collection<ProductKey> keys) {
        String[] aldiSkus = keys.stream().flatMap(key -> key.aldiSku().stream()).distinct().toArray(String[]::new);
        String[] offCodes = keys.stream().flatMap(key -> key.offCode().stream()).distinct().toArray(String[]::new);
        if (aldiSkus.length == 0 && offCodes.length == 0) {
            return List.of();
        }
        // off:<code> trifft nur Produkte ohne Artikelnummer: Mit Artikelnummer lautet der Schlüssel aldi:<sku> (§4.2).
        List<ProductDetails.Row> rows = jdbc.sql(DETAIL_SELECT
                        + "WHERE p.aldi_sku = ANY(?) OR (p.aldi_sku IS NULL AND p.off_code = ANY(?))")
                .param(aldiSkus)
                .param(offCodes)
                .query(ProductDetails.ROW)
                .list();
        return withPriceHistory(rows);
    }

    /**
     * Über {@link VisibleProducts}: Ein Produkt ohne aktuellen Preis gilt in der Listenzusammenfassung als nicht im
     * Katalog (§5.2), wie in der Suche. Eine Abfrage für die ganze Liste; Nährwerte ungerundet (§4.4).
     */
    @Override
    public List<ShoppingListProduct> shoppingListProducts(Collection<ProductKey> keys) {
        String[] aldiSkus = keys.stream().flatMap(key -> key.aldiSku().stream()).distinct().toArray(String[]::new);
        String[] offCodes = keys.stream().flatMap(key -> key.offCode().stream()).distinct().toArray(String[]::new);
        if (aldiSkus.length == 0 && offCodes.length == 0) {
            return List.of();
        }
        // Schlüsselabgleich wie in details(): off:<code> trifft nur Produkte ohne Artikelnummer (§4.2).
        return jdbc.sql("SELECT p.aldi_sku, p.off_code, p.name, p.package_grams, p.unit, cp.price_cents,"
                        + " p.protein100, p.fat100, p.carbs100, p.kcal100 FROM " + VisibleProducts.FROM
                        + " WHERE p.aldi_sku = ANY(?) OR (p.aldi_sku IS NULL AND p.off_code = ANY(?))")
                .param(aldiSkus)
                .param(offCodes)
                .query((rs, rowNum) -> new ShoppingListProduct(
                        ProductKey.of(rs.getString("aldi_sku"), rs.getString("off_code")).value(),
                        rs.getString("name"),
                        rs.getInt("package_grams"),
                        rs.getString("unit"),
                        rs.getLong("price_cents"),
                        rs.getBigDecimal("protein100"),
                        rs.getBigDecimal("fat100"),
                        rs.getBigDecimal("carbs100"),
                        rs.getBigDecimal("kcal100")))
                .list();
    }

    /** Lädt die Preise aller Zeilen in einer Abfrage, neueste zuerst, und baut daraus die Details. */
    private List<ProductDetail> withPriceHistory(List<ProductDetails.Row> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Long[] ids = rows.stream().map(ProductDetails.Row::id).toArray(Long[]::new);
        Map<Long, List<PriceHistoryEntry>> prices = jdbc.sql("""
                        SELECT product_id, price_cents, scraped_at, is_current FROM price
                        WHERE product_id = ANY(?)
                        ORDER BY scraped_at DESC, id DESC""")
                .param(ids)
                .query(ProductDetails.PRICE)
                .list()
                .stream()
                // toList() behält je Produkt die Reihenfolge der Abfrage bei: neueste zuerst.
                .collect(Collectors.groupingBy(ProductDetails.Price::productId,
                        Collectors.mapping(ProductDetails.Price::entry, Collectors.toList())));
        return rows.stream()
                .map(row -> ProductDetails.assemble(row, prices.getOrDefault(row.id(), List.of())))
                .toList();
    }

    /**
     * {@code ON CONFLICT DO NOTHING} statt vorher zu suchen: Die Seiten werden parallel geschrieben, und zwei Seiten
     * mit derselben Artikelnummer dürfen nicht zwei Produkte anlegen. Ohne {@code RETURNING}-Zeile gab es das Produkt
     * schon.
     */
    @Override
    public long findOrCreateAldiProduct(NewAldiProduct product) {
        Optional<Long> created = jdbc.sql("""
                        INSERT INTO product (aldi_sku, name, category, package_grams, unit,
                                             kcal100, protein100, fat100, carbs100, source)
                        VALUES (:sku, :name, :category, :packageGrams, :unit,
                                :kcal, :protein, :fat, :carbs, 'ALDI')
                        ON CONFLICT (aldi_sku) DO NOTHING
                        RETURNING id""")
                .param("sku", product.aldiSku())
                .param("name", product.name())
                .param("category", product.category(), Types.VARCHAR)
                .param("packageGrams", product.packageGrams())
                .param("unit", product.unit().name())
                .param("kcal", product.nutrition().kcal())
                .param("protein", product.nutrition().protein())
                .param("fat", product.nutrition().fat())
                .param("carbs", product.nutrition().carbs())
                .query(Long.class)
                .optional();
        return created.orElseGet(() -> jdbc.sql("SELECT id FROM product WHERE aldi_sku = :sku")
                .param("sku", product.aldiSku())
                .query(Long.class)
                .single());
    }

    /**
     * Sperrt zuerst die Produktzeile, damit zwei gleichzeitige Preise für dasselbe Produkt nacheinander laufen: Ohne
     * die Sperre sähen beide keinen aktuellen Preis und der zweite verletzte {@code price_one_current_per_product}.
     */
    @Override
    public void recordPrice(long productId, long priceCents, String sourceName, Instant scrapedAt) {
        jdbc.sql("SELECT id FROM product WHERE id = :id FOR UPDATE")
                .param("id", productId)
                .query(Long.class)
                .single();
        Optional<CurrentPrice> current = jdbc.sql("""
                        SELECT id, price_cents, scraped_at FROM price WHERE product_id = :id AND is_current""")
                .param("id", productId)
                .query((rs, rowNum) -> new CurrentPrice(rs.getLong("id"), rs.getLong("price_cents"),
                        rs.getObject("scraped_at", OffsetDateTime.class).toInstant()))
                .optional();

        if (current.isPresent()) {
            CurrentPrice price = current.get();
            if (scrapedAt.isBefore(price.scrapedAt())) {
                return; // älterer Stand, etwa aus einem alten Snapshot: die Historie nicht umschreiben
            }
            if (price.priceCents() == priceCents) {
                jdbc.sql("UPDATE price SET scraped_at = :scrapedAt WHERE id = :id")
                        .param("scrapedAt", Timestamp.from(scrapedAt))
                        .param("id", price.id())
                        .update();
                return;
            }
            jdbc.sql("UPDATE price SET is_current = false WHERE id = :id")
                    .param("id", price.id())
                    .update();
        }
        jdbc.sql("""
                        INSERT INTO price (product_id, price_cents, source_name, scraped_at, is_current)
                        VALUES (:productId, :priceCents, :sourceName, :scrapedAt, true)""")
                .param("productId", productId)
                .param("priceCents", priceCents)
                .param("sourceName", sourceName)
                .param("scrapedAt", Timestamp.from(scrapedAt))
                .update();
    }

    private record CurrentPrice(long id, long priceCents, Instant scrapedAt) {
    }
}
