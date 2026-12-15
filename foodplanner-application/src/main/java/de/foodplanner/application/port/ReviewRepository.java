package de.foodplanner.application.port;

import java.util.List;

/**
 * Lesender Zugriff auf die Review-Arbeit (§5.3): gescrapte Zeilen mit offenen Kandidaten und Zeilen ohne Treffer.
 * Entscheidungen schreiben die Handler aus #16, nicht dieser Port.
 */
public interface ReviewRepository {

    /**
     * Zeilen mit mindestens einem offenen ({@code PENDING}) Kandidaten, außer {@code RESOLVED} und {@code NOT_FOOD}; je
     * Zeile höchstens fünf offene Kandidaten nach {@code rank}, von Hand verknüpfte haben keinen Rang und stehen vorn.
     * Zeilen mit einem offenen, von Hand verknüpften Kandidaten stehen zuerst, danach nach der Konfidenz des besten
     * offenen Kandidaten absteigend, Zeilen ohne Konfidenz am Ende, bei Gleichstand nach ihrer ID.
     */
    PagedResult<ReviewBlock> blocks(ReviewFilter filter, PageRequest page);

    /** Anzahl der Zeilen aus {@link #blocks} je Kategorie, ohne Filter und ohne Zeilen ohne Kategorie, sortiert. */
    List<CategoryCount> categories();

    /** Zeilen mit {@code search_state = 'NO_MATCH'}, nach ID sortiert. */
    PagedResult<UnmatchedRow> unmatched(PageRequest page);
}
