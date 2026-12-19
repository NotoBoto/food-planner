package de.foodplanner.api.admin;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.foodplanner.application.port.PagedResult;
import de.foodplanner.application.port.UnmatchedRow;
import de.foodplanner.application.review.unmatched.GetUnmatchedRowsHandler;
import de.foodplanner.application.review.unmatched.GetUnmatchedRowsQuery;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;

/** {@code GET /api/v1/admin/unmatched → 200 PagedResult<UnmatchedRow>} (§5.3). */
@RestController
@RequestMapping("/api/v1/admin/unmatched")
@SecurityRequirement(name = AdminConfig.OPENAPI_SCHEME)
class AdminUnmatchedController {

    private final GetUnmatchedRowsHandler handler;

    AdminUnmatchedController(GetUnmatchedRowsHandler handler) {
        this.handler = handler;
    }

    @GetMapping
    PagedResult<UnmatchedRow> unmatched(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return handler.handle(new GetUnmatchedRowsQuery(page, pageSize));
    }
}
