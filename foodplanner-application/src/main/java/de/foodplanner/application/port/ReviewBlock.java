package de.foodplanner.application.port;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Eine gescrapte Zeile mit ihren offenen Kandidaten (§5.3, §5.4).
 *
 * @param sourceUrl  Aldi-Seite, von der die Zeile stammt
 * @param unit       Einheit der Zeile, {@code G} oder {@code ML} (§6.1); gilt auch für die Packungsgrößen der
 *                   Kandidaten. {@code null}, wenn die Zeile keine hat
 * @param candidates offene Kandidaten, bester zuerst, höchstens fünf
 */
public record ReviewBlock(
        long scrapedItemId,
        String rawName,
        long priceCents,
        String sourceUrl,
        @Nullable String imageUrl,
        @Nullable String unit,
        List<ReviewCandidate> candidates) {
}
