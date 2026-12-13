package com.expensetracker.category;

import com.expensetracker.auth.AuthUtils;
import com.expensetracker.category.CategoryDtos.CategoryRequest;
import com.expensetracker.category.CategoryDtos.CategoryResponse;
import com.expensetracker.category.CategoryDtos.RuleRequest;
import com.expensetracker.category.CategoryDtos.RuleResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "Categories and rules")
public class CategoryController {

    private final CategoryService service;

    public CategoryController(CategoryService service) {
        this.service = service;
    }

    @GetMapping("/categories")
    public List<CategoryResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return service.list(AuthUtils.userId(jwt));
    }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    public CategoryResponse create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CategoryRequest request) {
        return service.create(AuthUtils.userId(jwt), request);
    }

    @PutMapping("/categories/{id}")
    public CategoryResponse update(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @Valid @RequestBody CategoryRequest request) {
        return service.update(AuthUtils.userId(jwt), id, request);
    }

    @DeleteMapping("/categories/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a category; its transactions become uncategorised")
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        service.delete(AuthUtils.userId(jwt), id);
    }

    @GetMapping("/rules")
    @Operation(summary = "Auto-categorisation rules, with how many transactions each one matches")
    public List<RuleResponse> rules(@AuthenticationPrincipal Jwt jwt) {
        return service.listRules(AuthUtils.userId(jwt));
    }

    @PostMapping("/rules")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create (or re-point) a keyword rule, optionally applying it to uncategorised transactions")
    public CategoryDtos.RuleSaved createRule(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RuleRequest request) {
        return service.createRule(AuthUtils.userId(jwt), request);
    }

    @DeleteMapping("/rules/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRule(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        service.deleteRule(AuthUtils.userId(jwt), id);
    }

    @PostMapping("/rules/apply")
    @Operation(summary = "Run all rules over existing transactions (by default only uncategorised ones)")
    public CategoryDtos.ApplyResult apply(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "true") boolean onlyUncategorised) {
        return new CategoryDtos.ApplyResult(service.applyRules(AuthUtils.userId(jwt), onlyUncategorised));
    }
}
