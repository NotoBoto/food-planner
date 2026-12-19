package de.foodplanner.infrastructure.product;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

import de.foodplanner.infrastructure.InfrastructureTestApplication;
import de.foodplanner.infrastructure.PostgresTestConfiguration;

/**
 * Die Trigramm-Schwelle der Suche (§5.5) kommt aus {@code connectionInitSql} des Pools, gesetzt von
 * {@link TrigramThresholdAutoConfiguration}, nicht aus der Datenbank.
 */
@SpringBootTest(classes = InfrastructureTestApplication.class)
@Import(PostgresTestConfiguration.class)
class TrigramThresholdTest {

    @Autowired
    JdbcClient jdbc;

    @Test
    void pooledConnectionHasThreshold() {
        assertThat(jdbc.sql("SHOW pg_trgm.word_similarity_threshold").query(String.class).single()).isEqualTo("0.4");
    }

    /**
     * In einer Transaktion, damit alle Abfragen dieselbe Verbindung nutzen. {@code pg_settings} kennt die Variable erst,
     * wenn pg_trgm in dieser Verbindung geladen ist; vorher ist sie nur ein Platzhalter, und die Abfrage fände keine
     * Zeile. Ohne den Aufruf von {@code similarity} hinge der Test davon ab, ob die Verbindung aus dem Pool schon einmal
     * eine Trigramm-Suche ausgeführt hat.
     */
    @Test
    @Transactional
    void thresholdComesFromPoolNotFromDatabaseDefault() {
        jdbc.sql("SELECT similarity('a', 'a')").query(Double.class).single();
        assertThat(jdbc.sql("SELECT current_setting('pg_trgm.word_similarity_threshold')").query(String.class).single())
                .isEqualTo("0.4");
        assertThat(jdbc.sql("SELECT reset_val FROM pg_settings WHERE name = 'pg_trgm.word_similarity_threshold'")
                .query(String.class).single()).isEqualTo("0.6");
    }
}
