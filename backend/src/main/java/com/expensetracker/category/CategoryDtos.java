package com.expensetracker.category;

import com.expensetracker.transaction.TxnType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class CategoryDtos {

    private CategoryDtos() {
    }

    public record CategoryRequest(
            @NotBlank @Size(max = 60) String name,
            @NotNull TxnType kind,
            @Size(max = 16) String icon) {
    }

    public record CategoryResponse(Long id, String name, TxnType kind, String icon, long transactionCount) {
    }

    public record RuleRequest(
            @NotBlank @Size(min = 2, max = 100) String keyword,
            @NotNull Long categoryId,
            /* Also recategorise matching transactions that are still uncategorised. */
            boolean applyToExisting) {
    }

    public record RuleResponse(Long id, String keyword, Long categoryId, String categoryName, String categoryIcon,
            long matchingTransactions) {
    }

    public record RuleSaved(RuleResponse rule, int transactionsUpdated) {
    }

    public record ApplyResult(int transactionsUpdated) {
    }
}
