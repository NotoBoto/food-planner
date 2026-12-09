package de.foodplanner.infrastructure.seed;

import java.time.Instant;

public record SeedPrice(int priceCents, String sourceName,
                        Instant scrapedAt, boolean isCurrent) {}
