package de.foodplanner.api;

import de.foodplanner.infrastructure.seed.SeedLoader;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/**
 * Befüllt beim Start einen leeren Katalog aus {@code seed.path} (§9.1). Ohne {@code seed.path} passiert nichts.
 *
 * <p>Läuft nach Flyway ({@link DependsOnDatabaseInitialization}), aber vor dem Start des Webservers
 * ({@link SmartInitializingSingleton} statt {@code ApplicationRunner}). So meldet {@code /health} erst {@code UP},
 * wenn der Seed geschrieben ist, und ein fehlerhafter Seed verhindert den Start, bevor die API erreichbar war.
 */
@Component
@DependsOnDatabaseInitialization
class SeedRunner implements SmartInitializingSingleton {

    private final SeedLoader loader;
    private final String seedPath;

    SeedRunner(SeedLoader loader, @Value("${seed.path}") String seedPath) {
        this.loader = loader;
        this.seedPath = seedPath;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (seedPath.isBlank()) return;
        loader.load(Path.of(seedPath));
    }
}
