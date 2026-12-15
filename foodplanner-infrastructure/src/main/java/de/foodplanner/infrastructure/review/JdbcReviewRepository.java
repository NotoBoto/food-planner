package de.foodplanner.infrastructure.review;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
import de.foodplanner.infrastructure.product.Nutrients;
import de.foodplanner.infrastructure.product.OffProductUrl;

/**
 * {@link ReviewRepository} über PostgreSQL (§5.3). Liste und Kategorien lesen dieselben Zeilen über
 * {@link #HAS_OPEN_CANDIDATE}, damit die Zahlen im Filter zur Liste passen.
 *
 * <p>Die Liste braucht zwei Abfragen: die Seite der Zeilen samt Gesamtzahl per {@code count(*) OVER ()}, dann die
 * Kandidaten genau dieser Zeilen. Nur eine Seite hinter dem Ende braucht eine eigene Zählung.
 */
@Repository
class JdbcReviewRepository implements ReviewRepository {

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

    JdbcReviewRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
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
