package de.foodplanner.infrastructure;

import java.net.URI;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import de.foodplanner.application.ScrapedPage;
import de.foodplanner.application.ScrapedPageRepository;

/** {@link ScrapedPageRepository} über {@link JdbcClient} mit handgeschriebenem SQL (§4.1). */
@Repository
@ConditionalOnProperty(name = "ingestion.enabled", havingValue = "true")
public class JdbcScrapedPageRepository implements ScrapedPageRepository {

    private final JdbcClient jdbc;

    public JdbcScrapedPageRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<ScrapedPage> findByUrl(URI url) {
        return jdbc.sql("SELECT url, last_modified, fetched_at FROM scraped_page WHERE url = :url")
                .param("url", url.toString())
                .query((rs, rowNum) -> {
                    Timestamp lastModified = rs.getTimestamp("last_modified");
                    return new ScrapedPage(URI.create(rs.getString("url")),
                            lastModified == null ? null : lastModified.toInstant(),
                            rs.getTimestamp("fetched_at").toInstant());
                })
                .optional();
    }

    /** Lässt eine Bindung an ein Produkt unangetastet: Sie überlebt jeden erneuten Abruf der Seite. */
    @Override
    public void save(ScrapedPage page) {
        jdbc.sql("""
                        INSERT INTO scraped_page (url, last_modified, fetched_at)
                        VALUES (:url, :lastModified, :fetchedAt)
                        ON CONFLICT (url) DO UPDATE
                            SET last_modified = excluded.last_modified, fetched_at = excluded.fetched_at""")
                .param("url", page.url().toString())
                .param("lastModified", page.lastModified() == null ? null : Timestamp.from(page.lastModified()),
                        Types.TIMESTAMP)
                .param("fetchedAt", Timestamp.from(page.fetchedAt()))
                .update();
    }

    @Override
    public Optional<Long> boundProductId(URI url) {
        return jdbc.sql("SELECT product_id FROM scraped_page WHERE url = :url AND product_id IS NOT NULL")
                .param("url", url.toString())
                .query(Long.class)
                .optional();
    }

    @Override
    public void bind(URI url, long productId, Instant fetchedAt) {
        jdbc.sql("""
                        INSERT INTO scraped_page (url, fetched_at, product_id)
                        VALUES (:url, :fetchedAt, :productId)
                        ON CONFLICT (url) DO UPDATE SET product_id = excluded.product_id""")
                .param("url", url.toString())
                .param("fetchedAt", Timestamp.from(fetchedAt))
                .param("productId", productId)
                .update();
    }
}
