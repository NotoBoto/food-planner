package de.foodplanner.infrastructure.seed;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.*;

@Testcontainers
class SeedLoaderTest {

    // Image-Tag wie beim Dienst db in docker-compose.yml (#5)
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    static DriverManagerDataSource dataSource;
    static JdbcClient jdbc;
    static SeedLoader loader;

    @TempDir
    Path tempDir;

    @BeforeAll
    static void setUp() {
        dataSource = new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();

        jdbc = JdbcClient.create(dataSource);
        loader = new SeedLoader(
                JsonMapper.builder().build(),
                new JdbcTemplate(dataSource),
                new TransactionTemplate(new DataSourceTransactionManager(dataSource)));
    }

    @BeforeEach
    void tabellenLeeren() {
        // ANPASSEN: Tabellennamen aus V1__*.sql; CASCADE erledigt die Fremdschlüssel
        jdbc.sql("truncate product, price, scraped_page restart identity cascade").update();
    }

    @Test
    void leereDbWirdBefuellt() {
        loader.load(resource("seed/products.json"));

        assertThat(count("select count(*) from product")).isEqualTo(3);
        assertThat(count("select count(*) from price")).isEqualTo(4);
        assertThat(count("""
                select count(*) from (select product_id from price where is_current
                group by product_id having count(*) = 1) t""")).isEqualTo(3);
        assertThat(count("select count(*) from scraped_page")).isEqualTo(1);
    }

    @Test
    void zweiterLaufSchreibtNichts() {
        loader.load(resource("seed/products.json"));
        List<Long> ids = jdbc.sql("select id from product order by id").query(Long.class).list();

        loader.load(resource("seed/products.json"));

        assertThat(jdbc.sql("select id from product order by id").query(Long.class).list()).isEqualTo(ids);
        assertThat(count("select count(*) from price")).isEqualTo(4);
    }

    @Test
    void falscheVersionBrichtAb(@TempDir Path dir) throws IOException {
        Path f = Files.writeString(dir.resolve("seed.json"), "{\"version\":2,\"products\":[]}");

        assertThatThrownBy(() -> loader.load(f)).isInstanceOf(IllegalStateException.class);
        assertThat(count("select count(*) from product")).isZero();
    }

    @Test
    void fehlendeDateiIstKeinFehler(@TempDir Path dir) {
        assertThatCode(() -> loader.load(dir.resolve("gibt-es-nicht.json"))).doesNotThrowAnyException();
        assertThat(count("select count(*) from product")).isZero();
    }

    @Test
    void falscherProductKeyRolltZurueck() throws Exception {
        // Datei aus products.json ableiten: beim LETZTEN Produkt den Key kaputt machen
        String json = Files.readString(resource("seed/products.json"))
                .replace("\"productKey\": \"aldi:4061458099999\"", "\"productKey\": \"aldi:falsch\"");
        Path f = Files.writeString(tempDir.resolve("kaputt.json"), json);

        assertThatThrownBy(() -> loader.load(f)).isInstanceOf(IllegalStateException.class);
        assertThat(count("select count(*) from product")).isZero();
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    private Path resource(String name) {
        try {
            return Path.of(Objects.requireNonNull(getClass().getResource("/" + name)).toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }
}