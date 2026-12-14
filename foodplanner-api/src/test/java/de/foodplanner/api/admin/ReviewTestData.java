package de.foodplanner.api.admin;

import java.math.BigDecimal;
import java.sql.Types;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Legt gescrapte Zeilen und Kandidaten per SQL an, solange {@code search-off} (#15) nichts schreibt. Per
 * {@code @Import} einbinden.
 */
class ReviewTestData {

    /** Admin-Schlüssel der Testkontexte; alle Admin-Tests mit Schlüssel teilen sich so einen Kontext. */
    static final String KEY = "test-schluessel";

    private final JdbcClient jdbc;
    private int urlCounter;

    ReviewTestData(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Eine Zeile, die gesucht wurde ({@code SEARCHED}), 199 Cent, Einheit {@code G}, ohne Kategorie und Bild, mit
     * eigener URL.
     */
    ItemBuilder item(String rawName) {
        return new ItemBuilder(rawName);
    }

    /** Ein offener Kandidat mit Konfidenz und Rang, ohne Packungsgröße, Nährwerte und Bild. */
    CandidateBuilder candidate(long itemId, String offCode, String confidence, int rank) {
        return new CandidateBuilder(itemId, offCode, new BigDecimal(confidence), rank);
    }

    final class ItemBuilder {

        private final String rawName;
        private long priceCents = 199;
        private @Nullable String category;
        private @Nullable String imageUrl;
        private @Nullable String unit = "G";
        private String searchState = "SEARCHED";
        private String url;

        private ItemBuilder(String rawName) {
            this.rawName = rawName;
            this.url = "https://www.aldi-sued.de/de/p.artikel." + ++urlCounter + ".html";
        }

        ItemBuilder url(String value) {
            url = value;
            return this;
        }

        ItemBuilder price(long cents) {
            priceCents = cents;
            return this;
        }

        ItemBuilder category(@Nullable String value) {
            category = value;
            return this;
        }

        ItemBuilder imageUrl(String value) {
            imageUrl = value;
            return this;
        }

        ItemBuilder unit(@Nullable String value) {
            unit = value;
            return this;
        }

        ItemBuilder searchState(String value) {
            searchState = value;
            return this;
        }

        long insert() {
            return jdbc.sql("""
                            INSERT INTO scraped_item (raw_name, price_cents, url, scraped_at, category, image_url,
                                                      search_state, unit)
                            VALUES (:rawName, :priceCents, :url, now(), :category, :imageUrl, :searchState, :unit)
                            RETURNING id""")
                    .param("rawName", rawName)
                    .param("priceCents", priceCents)
                    .param("url", url)
                    .param("category", category, Types.VARCHAR)
                    .param("imageUrl", imageUrl, Types.VARCHAR)
                    .param("searchState", searchState)
                    .param("unit", unit, Types.VARCHAR)
                    .query(Long.class)
                    .single();
        }
    }

    final class CandidateBuilder {

        private final long itemId;
        private final String offCode;
        private @Nullable BigDecimal confidence;
        private @Nullable Integer rank;
        private boolean manual;
        private @Nullable String name;
        private @Nullable String brand;
        private @Nullable Integer packageGrams;
        private @Nullable Integer packageGramsFromScrapedName;
        private @Nullable String imageUrl;
        private @Nullable BigDecimal protein;
        private @Nullable BigDecimal fat;
        private @Nullable BigDecimal carbs;
        private @Nullable BigDecimal kcal;
        private String status = "PENDING";

        private CandidateBuilder(long itemId, String offCode, BigDecimal confidence, int rank) {
            this.itemId = itemId;
            this.offCode = offCode;
            this.confidence = confidence;
            this.rank = rank;
            this.name = "Kandidat " + offCode;
        }

        /** Von Hand verknüpft: ohne Konfidenz und Rang. */
        CandidateBuilder manual() {
            manual = true;
            confidence = null;
            rank = null;
            return this;
        }

        CandidateBuilder name(@Nullable String value) {
            name = value;
            return this;
        }

        CandidateBuilder brand(String value) {
            brand = value;
            return this;
        }

        CandidateBuilder packageGrams(@Nullable Integer fromOff, @Nullable Integer fromScrapedName) {
            packageGrams = fromOff;
            packageGramsFromScrapedName = fromScrapedName;
            return this;
        }

        CandidateBuilder imageUrl(String value) {
            imageUrl = value;
            return this;
        }

        CandidateBuilder nutrition(String protein100, String fat100, String carbs100, String kcal100) {
            protein = new BigDecimal(protein100);
            fat = new BigDecimal(fat100);
            carbs = new BigDecimal(carbs100);
            kcal = new BigDecimal(kcal100);
            return this;
        }

        /** {@code APPROVED} oder {@code REJECTED}; setzt {@code decided_at}. */
        CandidateBuilder decided(String value) {
            status = value;
            return this;
        }

        long insert() {
            return jdbc.sql("""
                            INSERT INTO off_candidate (scraped_item_id, off_code, name, brand, package_grams,
                                                       package_grams_from_scraped_name, image_url, kcal100,
                                                       protein100, fat100, carbs100, confidence, rank, is_manual,
                                                       status, decided_at)
                            VALUES (:itemId, :offCode, :name, :brand, :packageGrams, :fromScrapedName, :imageUrl,
                                    :kcal, :protein, :fat, :carbs, :confidence, :rank, :manual, :status,
                                    CASE WHEN :status = 'PENDING' THEN NULL ELSE now() END)
                            RETURNING id""")
                    .param("itemId", itemId)
                    .param("offCode", offCode)
                    .param("name", name, Types.VARCHAR)
                    .param("brand", brand, Types.VARCHAR)
                    .param("packageGrams", packageGrams, Types.INTEGER)
                    .param("fromScrapedName", packageGramsFromScrapedName, Types.INTEGER)
                    .param("imageUrl", imageUrl, Types.VARCHAR)
                    .param("kcal", kcal, Types.NUMERIC)
                    .param("protein", protein, Types.NUMERIC)
                    .param("fat", fat, Types.NUMERIC)
                    .param("carbs", carbs, Types.NUMERIC)
                    .param("confidence", confidence, Types.NUMERIC)
                    .param("rank", rank, Types.SMALLINT)
                    .param("manual", manual)
                    .param("status", status)
                    .query(Long.class)
                    .single();
        }
    }
}
