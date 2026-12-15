package de.foodplanner.infrastructure.review;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import de.foodplanner.application.port.ReviewRepository;
import de.foodplanner.domain.Per100g;
import de.foodplanner.domain.ScrapedRow;
import de.foodplanner.domain.SearchState;

/** {@link ReviewRepository} über {@link JdbcClient} mit handgeschriebenem SQL (§4.1). */
@Repository
public class JdbcReviewRepository implements ReviewRepository {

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
}
