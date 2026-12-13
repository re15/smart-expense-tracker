package com.expensetracker.transaction;

import com.expensetracker.category.CategoryDtos;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class TransactionDtos {

    private TransactionDtos() {
    }

    public record TransactionRequest(
            @NotNull LocalDate date,
            @NotBlank @Size(max = 255) String description,
            @NotNull TxnType type,
            @NotNull @DecimalMin(value = "0.01", message = "must be greater than zero")
            @DecimalMax("999999999.99") @Digits(integer = 12, fraction = 2) BigDecimal amount,
            /* Defaults to the user's base currency. */
            @Pattern(regexp = "[A-Za-z]{3}", message = "must be a 3-letter currency code") String currency,
            /* Leave empty to let the rules pick one. */
            Long categoryId,
            @Size(max = 500) String notes) {
    }

    public record TransactionResponse(Long id, LocalDate date, String description, TxnType type, BigDecimal amount,
            String currency, BigDecimal fxRate, BigDecimal amountBase, Long categoryId, String categoryName,
            String categoryIcon, String notes, Long importBatchId, String suggestedKeyword, Instant createdAt) {
    }

    public record PageResponse<T>(List<T> items, int page, int size, long totalItems, int totalPages,
            BigDecimal totalIncome, BigDecimal totalExpense) {
    }

    public record CategoryChange(
            /* null = uncategorised */
            Long categoryId,
            /* Create a rule from this description's merchant and apply it to other uncategorised transactions. */
            boolean remember) {
    }

    public record CategoryChangeResult(TransactionResponse transaction, CategoryDtos.RuleResponse rule,
            int otherTransactionsUpdated) {
    }

    public enum BulkAction { CATEGORIZE, DELETE }

    public record BulkRequest(@NotEmpty @Size(max = 1000) List<Long> ids, @NotNull BulkAction action, Long categoryId) {
    }

    public record BulkResult(int affected) {
    }

    public record DuplicateGroup(String reason, List<TransactionResponse> transactions) {
    }

    public record DismissRequest(@NotEmpty @Size(max = 100) List<Long> ids) {
    }
}
