package de.foodplanner.application.review;

import java.util.List;

import de.foodplanner.application.port.CategoryCount;
import de.foodplanner.application.port.PageRequest;
import de.foodplanner.application.port.PagedResult;
import de.foodplanner.application.port.ReviewBlock;
import de.foodplanner.application.port.ReviewFilter;
import de.foodplanner.application.port.ReviewRepository;
import de.foodplanner.application.port.UnmatchedRow;

/** Handgeschriebenes Fake: hält den letzten Aufruf fest und liefert leere Ergebnisse. */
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

    private void record(String method, ReviewFilter filter, PageRequest page) {
        this.method = method;
        this.filter = filter;
        this.page = page;
        calls++;
    }
}
