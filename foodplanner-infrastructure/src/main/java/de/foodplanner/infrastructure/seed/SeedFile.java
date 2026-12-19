package de.foodplanner.infrastructure.seed;

import java.util.List;

public record SeedFile(int version, List<SeedProduct> products) {}
