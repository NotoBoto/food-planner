package de.foodplanner.application.review.unmatched;

import org.junit.jupiter.api.Test;

import de.foodplanner.application.port.PageRequest;
import de.foodplanner.application.review.FakeReviewRepository;

import static org.assertj.core.api.Assertions.assertThat;

class GetUnmatchedRowsHandlerTest {

    private final FakeReviewRepository repository = new FakeReviewRepository();
    private final GetUnmatchedRowsHandler handler = new GetUnmatchedRowsHandler(repository);

    @Test
    void passesPageToThePort() {
        handler.handle(new GetUnmatchedRowsQuery(3, 50));

        assertThat(repository.method).isEqualTo("unmatched");
        assertThat(repository.page).isEqualTo(new PageRequest(3, 50));
    }
}
