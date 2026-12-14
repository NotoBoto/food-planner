package de.foodplanner.application.review.blocks;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import de.foodplanner.application.port.PageRequest;
import de.foodplanner.application.port.ReviewFilter;
import de.foodplanner.application.review.FakeReviewRepository;

import static org.assertj.core.api.Assertions.assertThat;

class GetReviewBlocksHandlerTest {

    private final FakeReviewRepository repository = new FakeReviewRepository();
    private final GetReviewBlocksHandler handler = new GetReviewBlocksHandler(repository);

    @Test
    void passesFilterAndPageToThePort() {
        handler.handle(new GetReviewBlocksQuery("Molkerei", new BigDecimal("0.9"), 2, 20));

        assertThat(repository.method).isEqualTo("blocks");
        assertThat(repository.filter).isEqualTo(new ReviewFilter("Molkerei", new BigDecimal("0.9")));
        assertThat(repository.page).isEqualTo(new PageRequest(2, 20));
    }

    @Test
    void emptyOrBlankCategoryIsNoFilter() {
        for (String category : new String[] {null, "", "  "}) {
            handler.handle(new GetReviewBlocksQuery(category, null, 1, 20));

            assertThat(repository.filter).isEqualTo(new ReviewFilter(null, null));
        }
    }
}
