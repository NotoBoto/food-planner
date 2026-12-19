package de.foodplanner.application.review;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import de.foodplanner.application.port.CategoryCount;
import de.foodplanner.application.port.PageRequest;
import de.foodplanner.application.port.PagedResult;
import de.foodplanner.application.port.ReviewBlock;
import de.foodplanner.application.port.ReviewFilter;
import de.foodplanner.application.port.ReviewRepository;
import de.foodplanner.application.port.UnmatchedRow;
import de.foodplanner.domain.ScrapedRow;
import de.foodplanner.domain.SearchState;

/**
 * Handgeschriebenes Fake für die lesenden Methoden: hält den letzten Aufruf fest und liefert leere Ergebnisse. Die
 * schreibenden Methoden rufen die Handler aus Teil 1 nie auf.
 */
public class FakeReviewRepository implements ReviewRepository {

    public String method;
    public ReviewFilter filter;
    public PageRequest page;
    public int calls;

    @Override
    public PagedResult<ReviewBlock> blocks(ReviewFilter filter, PageRequest page) {
        record("blocks", filter, page);
        return PagedResult.of(List.of(), page, 0);
    }

    @Override
    public List<CategoryCount> categories() {
        record("categories", null, null);
        return List.of(new CategoryCount("Molkerei", 2));
    }

    @Override
    public PagedResult<UnmatchedRow> unmatched(PageRequest page) {
        record("unmatched", null, page);
        return PagedResult.of(List.of(), page, 0);
    }

    @Override
    public Optional<Long> scrapedItemIdByUrl(String url) {
        throw new UnsupportedOperationException();
    }

    @Override
    public long enqueue(ScrapedRow row, SearchState state, Instant scrapedAt) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void refreshScrapedFields(long scrapedItemId, ScrapedRow row) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void markResolved(long scrapedItemId) {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean markNotFood(long scrapedItemId) {
        throw new UnsupportedOperationException();
    }

    private void record(String method, ReviewFilter filter, PageRequest page) {
        this.method = method;
        this.filter = filter;
        this.page = page;
        calls++;
    }
}
