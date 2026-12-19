package de.foodplanner.application.review.categories;

import org.junit.jupiter.api.Test;

import de.foodplanner.application.port.CategoryCount;
import de.foodplanner.application.review.FakeReviewRepository;

import static org.assertj.core.api.Assertions.assertThat;

class GetReviewCategoriesHandlerTest {

    private final FakeReviewRepository repository = new FakeReviewRepository();
    private final GetReviewCategoriesHandler handler = new GetReviewCategoriesHandler(repository);

    @Test
    void returnsTheCountsOfThePort() {
        assertThat(handler.handle(new GetReviewCategoriesQuery())).containsExactly(new CategoryCount("Molkerei", 2));
        assertThat(repository.method).isEqualTo("categories");
    }
}
