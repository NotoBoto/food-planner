package de.foodplanner.api;

import de.foodplanner.infrastructure.seed.SeedLoader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/**
 * Befüllt beim Start einen leeren Katalog aus {@code seed.path} (§9.1). Läuft als {@link ApplicationRunner}, also
 * nachdem Flyway das Schema migriert hat. Ohne {@code seed.path} passiert nichts.
 */
@Component
class SeedRunner implements ApplicationRunner {

    private final SeedLoader loader;
    private final String seedPath;

    SeedRunner(SeedLoader loader, @Value("${seed.path}") String seedPath) {
        this.loader = loader;
        this.seedPath = seedPath;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (seedPath.isBlank()) return;
        loader.load(Path.of(seedPath));
    }
}
