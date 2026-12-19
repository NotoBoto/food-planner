package de.foodplanner.application.review.unmatched;

import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import de.foodplanner.application.port.PageRequest;
import de.foodplanner.application.port.PagedResult;
import de.foodplanner.application.port.ReviewRepository;
import de.foodplanner.application.port.UnmatchedRow;
import jakarta.validation.Valid;

/** Zeilen ohne Treffer ({@code NO_MATCH}), nach ID sortiert (§5.3). */
@Service
@Validated
public class GetUnmatchedRowsHandler {

    private final ReviewRepository reviewRepository;

    public GetUnmatchedRowsHandler(ReviewRepository reviewRepository) {
        this.reviewRepository = reviewRepository;
    }

    public PagedResult<UnmatchedRow> handle(@Valid GetUnmatchedRowsQuery query) {
        return reviewRepository.unmatched(new PageRequest(query.page(), query.pageSize()));
    }
}
