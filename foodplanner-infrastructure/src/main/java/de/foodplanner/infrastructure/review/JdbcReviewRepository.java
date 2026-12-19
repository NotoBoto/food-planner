package de.foodplanner.infrastructure.review;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import de.foodplanner.application.port.CategoryCount;
import de.foodplanner.application.port.PageRequest;
import de.foodplanner.application.port.PagedResult;
import de.foodplanner.application.port.ReviewBlock;
import de.foodplanner.application.port.ReviewCandidate;
import de.foodplanner.application.port.ReviewFilter;
import de.foodplanner.application.port.ReviewRepository;
import de.foodplanner.application.port.UnmatchedRow;
import de.foodplanner.domain.Per100g;
import de.foodplanner.domain.ScrapedRow;
import de.foodplanner.domain.SearchState;
import de.foodplanner.infrastructure.product.Nutrients;
import de.foodplanner.infrastructure.product.OffProductUrl;

/**
 * {@link ReviewRepository} über {@link JdbcClient} mit handgeschriebenem SQL (§4.1). Schreibt gescrapte Zeilen beim
 * Scrape (§6.1) und liest die Review-Arbeit (§5.3). Liste und Kategorien lesen dieselben Zeilen über
 * {@link #HAS_OPEN_CANDIDATE}, damit die Zahlen im Filter zur Liste passen.
 *
 * <p>Die Liste braucht zwei Abfragen: die Seite der Zeilen samt Gesamtzahl per {@code count(*) OVER ()}, dann die
 * Kandidaten genau dieser Zeilen. Nur eine Seite hinter dem Ende braucht eine eigene Zählung.
 */
@Repository
public class JdbcReviewRepository implements ReviewRepository {

    /** Höchstzahl offener Kandidaten je Block (§5.3). */
    static final int MAX_CANDIDATES = 5;

    /**
     * Eine Zeile ist Review-Arbeit, solange sie einen offenen Kandidaten hat. {@code RESOLVED} und {@code NOT_FOOD} sind
     * es nie (§4.2), auch wenn noch Kandidaten offen sind. {@code NO_MATCH} bleibt drin, damit eine Zeile mit einem von
     * Hand verknüpften Kandidaten erscheint. Alias {@code si} für die Zeile.
     */
    private static final String HAS_OPEN_CANDIDATE = """
            si.search_state NOT IN ('RESOLVED', 'NOT_FOOD') AND \
            EXISTS (SELECT 1 FROM off_candidate oc WHERE oc.scraped_item_id = si.id AND oc.status = 'PENDING')""";

    /** Ob die Zeile einen offenen, von Hand verknüpften Kandidaten hat. */
    private static final String HAS_MANUAL = """
            EXISTS (SELECT 1 FROM off_candidate oc \
            WHERE oc.scraped_item_id = si.id AND oc.status = 'PENDING' AND oc.is_manual)""";

    /** Konfidenz des besten offenen Kandidaten; {@code max} übergeht von Hand verknüpfte ohne Konfidenz. */
    private static final String BEST_CONFIDENCE = """
            (SELECT max(oc.confidence) FROM off_candidate oc \
            WHERE oc.scraped_item_id = si.id AND oc.status = 'PENDING')""";

    private final JdbcClient jdbc;

    public JdbcReviewRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Long> scrapedItemIdByUrl(String url) {
        return jdbc.sql("SELECT id FROM scraped_item WHERE url = :url")
                .param("url", url)
                .query(Long.class)
                .optional();
    }

    @Override
    public long enqueue(ScrapedRow row, SearchState state, Instant scrapedAt) {
        return withScrapedFields(jdbc.sql("""
                        INSERT INTO scraped_item (raw_name, price_cents, url, scraped_at, search_state,
                                                  category, image_url, aldi_sku,
                                                  kcal100, protein100, fat100, carbs100,
                                                  package_grams, unit, nutrition_basis)
                        VALUES (:rawName, :priceCents, :url, :scrapedAt, :state,
                                :category, :imageUrl, :aldiSku,
                                :kcal, :protein, :fat, :carbs,
                                :packageGrams, :unit, :nutritionBasis)
                        RETURNING id"""), row)
                .param("priceCents", row.priceCents())
                .param("url", row.url())
                .param("scrapedAt", Timestamp.from(scrapedAt))
                .param("state", state.name())
                .query(Long.class)
                .single();
    }

    /**
     * {@code COALESCE(:neu, alt)} schreibt nur einen vorhandenen Wert; ein gleicher Wert ändert nichts. Die vier
     * Nährwerte kommen immer zusammen oder gar nicht ({@code scraped_item_nutrition_complete}), daher bleibt die Tabelle
     * auch spaltenweise vollständig. Preis, {@code scraped_at}, {@code search_state} und die URL stehen bewusst nicht in
     * der Liste (§4.4).
     */
    @Override
    public void refreshScrapedFields(long scrapedItemId, ScrapedRow row) {
        withScrapedFields(jdbc.sql("""
                        UPDATE scraped_item SET
                            raw_name        = COALESCE(:rawName, raw_name),
                            category        = COALESCE(:category, category),
                            image_url       = COALESCE(:imageUrl, image_url),
                            aldi_sku        = COALESCE(:aldiSku, aldi_sku),
                            kcal100         = COALESCE(:kcal, kcal100),
                            protein100      = COALESCE(:protein, protein100),
                            fat100          = COALESCE(:fat, fat100),
                            carbs100        = COALESCE(:carbs, carbs100),
                            package_grams   = COALESCE(:packageGrams, package_grams),
                            unit            = COALESCE(:unit, unit),
                            nutrition_basis = COALESCE(:nutritionBasis, nutrition_basis)
                        WHERE id = :id"""), row)
                .param("id", scrapedItemId)
                .update();
    }

    @Override
    public void markResolved(long scrapedItemId) {
        jdbc.sql("UPDATE scraped_item SET search_state = 'RESOLVED' WHERE id = :id")
                .param("id", scrapedItemId)
                .update();
    }

    @Override
    public boolean markNotFood(long scrapedItemId) {
        return jdbc.sql("""
                        UPDATE scraped_item SET search_state = 'NOT_FOOD'
                        WHERE id = :id AND search_state <> 'RESOLVED'""")
                .param("id", scrapedItemId)
                .update() > 0;
    }

    /** Die Felder, die sowohl das Anlegen als auch das Auffrischen schreibt; {@code null} mit festem SQL-Typ. */
    private static JdbcClient.StatementSpec withScrapedFields(JdbcClient.StatementSpec statement, ScrapedRow row) {
        Per100g nutrition = row.nutrition();
        return statement
                .param("rawName", row.rawName(), Types.VARCHAR)
                .param("category", row.category(), Types.VARCHAR)
                .param("imageUrl", row.imageUrl(), Types.VARCHAR)
                .param("aldiSku", row.aldiSku(), Types.VARCHAR)
                .param("kcal", nutrition == null ? null : nutrition.kcal(), Types.NUMERIC)
                .param("protein", nutrition == null ? null : nutrition.protein(), Types.NUMERIC)
                .param("fat", nutrition == null ? null : nutrition.fat(), Types.NUMERIC)
                .param("carbs", nutrition == null ? null : nutrition.carbs(), Types.NUMERIC)
                .param("packageGrams", row.packageGrams(), Types.INTEGER)
                .param("unit", row.unit() == null ? null : row.unit().name(), Types.VARCHAR)
                .param("nutritionBasis", row.nutritionBasis(), Types.VARCHAR);
    }

    @Override
    public PagedResult<ReviewBlock> blocks(ReviewFilter filter, PageRequest page) {
        Map<String, Object> params = new HashMap<>();
        List<String> conditions = new ArrayList<>();
        conditions.add(HAS_OPEN_CANDIDATE);
        if (filter.category() != null) {
            conditions.add("si.category = :category");
            params.put("category", filter.category());
        }
        String hits = "SELECT si.id, si.raw_name, si.price_cents, si.url, si.image_url, si.unit, "
                + BEST_CONFIDENCE + " AS best_confidence, " + HAS_MANUAL + " AS has_manual"
                + " FROM scraped_item si WHERE "
                + String.join(" AND ", conditions);
        // Erst außerhalb filtern, damit der Unterabfragewert nur einmal je Zeile entsteht.
        String where = "";
        if (filter.minConfidence() != null) {
            where = " WHERE best_confidence >= :minConfidence";
            params.put("minConfidence", filter.minConfidence());
        }
        String with = "WITH hits AS (" + hits + ") ";

        long[] total = {0};
        Map<Long, BlockRow> rows = new LinkedHashMap<>();
        jdbc.sql(with + "SELECT *, count(*) OVER () AS total_count FROM hits" + where
                        // Von Hand verknüpfte zuerst: Jemand hat gerade in „Ohne Treffer“ eine URL eingefügt und
                        // will den Block gleich übernehmen. Danach nach Konfidenz, Zeilen ohne am Ende.
                        + " ORDER BY has_manual DESC, best_confidence DESC NULLS LAST, id"
                        + " LIMIT :pageSize OFFSET :offset")
                .params(params)
                .param("pageSize", page.pageSize())
                .param("offset", page.offset())
                .query((ResultSet rs) -> {
                    total[0] = rs.getLong("total_count");
                    BlockRow row = new BlockRow(rs.getLong("id"), rs.getString("raw_name"), rs.getLong("price_cents"),
                            rs.getString("url"), rs.getString("image_url"), rs.getString("unit"));
                    rows.put(row.id(), row);
                });
        if (rows.isEmpty()) {
            if (page.offset() > 0) {
                // Seite hinter dem Ende: keine Zeile trägt die Gesamtzahl.
                total[0] = jdbc.sql(with + "SELECT count(*) FROM hits" + where)
                        .params(params)
                        .query(Long.class)
                        .single();
            }
            return PagedResult.of(List.of(), page, total[0]);
        }

        Map<Long, List<ReviewCandidate>> candidates = candidates(List.copyOf(rows.keySet()));
        List<ReviewBlock> blocks = rows.values().stream()
                .map(row -> new ReviewBlock(row.id(), row.rawName(), row.priceCents(), row.url(), row.imageUrl(),
                        row.unit(), candidates.getOrDefault(row.id(), List.of())))
                .toList();
        return PagedResult.of(blocks, page, total[0]);
    }

    /**
     * Die offenen Kandidaten der Zeilen, je Zeile höchstens {@link #MAX_CANDIDATES} nach {@code rank}. Von Hand
     * verknüpfte Kandidaten haben keinen Rang und stehen vorn, denn ein Mensch hat sie ausgesucht.
     */
    private Map<Long, List<ReviewCandidate>> candidates(List<Long> itemIds) {
        Map<Long, List<ReviewCandidate>> result = new HashMap<>();
        jdbc.sql("""
                        SELECT * FROM (
                            SELECT oc.*, row_number() OVER (
                                PARTITION BY oc.scraped_item_id ORDER BY oc.rank NULLS FIRST, oc.id) AS position
                            FROM off_candidate oc
                            WHERE oc.scraped_item_id IN (:itemIds) AND oc.status = 'PENDING') ranked
                        WHERE position <= :max
                        ORDER BY scraped_item_id, position""")
                .param("itemIds", itemIds)
                .param("max", MAX_CANDIDATES)
                .query((ResultSet rs) -> {
                    result.computeIfAbsent(rs.getLong("scraped_item_id"), id -> new ArrayList<>())
                            .add(candidate(rs));
                });
        return result;
    }

    /**
     * {@code packageGrams} ist der Wert aus Open Food Facts und, falls der fehlt, der aus dem Aldi-Namen; das Flag sagt,
     * welcher von beiden es ist (§5.4).
     */
    private static ReviewCandidate candidate(ResultSet rs) throws SQLException {
        Integer offGrams = rs.getObject("package_grams", Integer.class);
        Integer scrapedNameGrams = rs.getObject("package_grams_from_scraped_name", Integer.class);
        boolean fromScrapedName = offGrams == null && scrapedNameGrams != null;
        String offCode = rs.getString("off_code");
        BigDecimal confidence = rs.getBigDecimal("confidence");
        return new ReviewCandidate(
                rs.getLong("id"),
                offCode,
                rs.getString("name"),
                rs.getString("brand"),
                fromScrapedName ? scrapedNameGrams : offGrams,
                fromScrapedName,
                confidence,
                OffProductUrl.of(offCode),
                Nutrients.round(rs.getBigDecimal("protein100")),
                Nutrients.round(rs.getBigDecimal("fat100")),
                Nutrients.round(rs.getBigDecimal("carbs100")),
                Nutrients.round(rs.getBigDecimal("kcal100")),
                rs.getString("image_url"));
    }

    @Override
    public List<CategoryCount> categories() {
        return jdbc.sql("SELECT si.category, count(*) AS count FROM scraped_item si"
                        + " WHERE si.category IS NOT NULL AND " + HAS_OPEN_CANDIDATE
                        + " GROUP BY si.category ORDER BY si.category")
                .query((rs, rowNum) -> new CategoryCount(rs.getString("category"), rs.getLong("count")))
                .list();
    }

    @Override
    public PagedResult<UnmatchedRow> unmatched(PageRequest page) {
        long[] total = {0};
        List<UnmatchedRow> items = jdbc.sql("""
                        SELECT id, raw_name, price_cents, url, count(*) OVER () AS total_count
                        FROM scraped_item WHERE search_state = 'NO_MATCH'
                        ORDER BY id LIMIT :pageSize OFFSET :offset""")
                .param("pageSize", page.pageSize())
                .param("offset", page.offset())
                .query((rs, rowNum) -> {
                    total[0] = rs.getLong("total_count");
                    return new UnmatchedRow(rs.getLong("id"), rs.getString("raw_name"), rs.getLong("price_cents"),
                            rs.getString("url"));
                })
                .list();
        if (items.isEmpty() && page.offset() > 0) {
            total[0] = jdbc.sql("SELECT count(*) FROM scraped_item WHERE search_state = 'NO_MATCH'")
                    .query(Long.class)
                    .single();
        }
        return PagedResult.of(items, page, total[0]);
    }

    /** Eine Zeile der Seite, bevor ihre Kandidaten dazukommen. */
    private record BlockRow(long id, String rawName, long priceCents, String url, @Nullable String imageUrl,
            @Nullable String unit) {
    }
}
