package de.foodplanner.infrastructure.seed;

import java.time.Instant;

/** Ein Preis im Seed. Geld in ganzzahligen Cent (§4.4). */
public record SeedPrice(long priceCents, String sourceName,
                        Instant scrapedAt, boolean isCurrent) {}
