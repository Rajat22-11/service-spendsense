package com.spendsense.ledger.category;

import com.spendsense.ledger.common.NotFoundException;
import com.spendsense.ledger.user.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Without a service: the only rule, unique names, is kept by the database and answered with 409. */
@RestController
@RequestMapping("/api/categories")
public class CategoryController {

    record NewCategory(@NotBlank String name, @NotNull CategoryKind kind) {
    }

    record Rename(@NotBlank String name) {
    }

    record CategoryResponse(Long id, String name, CategoryKind kind) {
        static CategoryResponse from(Category category) {
            return new CategoryResponse(category.getId(), category.getName(), category.getKind());
        }
    }

    private final CategoryRepository categories;

    public CategoryController(CategoryRepository categories) {
        this.categories = categories;
    }

    @GetMapping
    Page<CategoryResponse> list(@AuthenticationPrincipal CurrentUser user, Pageable page) {
        return categories.findByUserIdOrderByIdDesc(user.id(),
                PageRequest.of(page.getPageNumber(), page.getPageSize())).map(CategoryResponse::from);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CategoryResponse add(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody NewCategory category) {
        return CategoryResponse.from(categories.save(
                new Category(user.id(), category.name().strip(), category.kind())));
    }

    @PatchMapping("/{id}")
    CategoryResponse rename(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                            @Valid @RequestBody Rename change) {
        Category category = categories.findByIdAndUserId(id, user.id()).orElseThrow(NotFoundException::new);
        category.rename(change.name().strip());
        return CategoryResponse.from(categories.save(category));
    }
}
