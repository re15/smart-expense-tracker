package com.expensetracker.budget;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;

public final class BudgetDtos {

    private BudgetDtos() {
    }

    public record BudgetRequest(
            /* null = overall budget */
            Long categoryId,
            @NotNull @DecimalMin(value = "1.00", message = "must be at least 1") @DecimalMax("999999999.99")
            @Digits(integer = 12, fraction = 2) BigDecimal monthlyLimit) {
    }

    public enum Level { OK, WARNING, OVER }

    public record BudgetStatus(Long id, Long categoryId, String name, String icon, BigDecimal monthlyLimit,
            BigDecimal spent, BigDecimal remaining, double percentUsed, Level level,
            /* Only for the current month: spent so far + what is usually spent in the rest of the month. */
            BigDecimal projected, Level projectedLevel) {
    }

    public record MonthBudgets(YearMonth month, String currency, int daysElapsed, int daysInMonth,
            List<BudgetStatus> budgets) {
    }

    public record AlertResponse(Long id, Long budgetId, String budgetName, YearMonth month, int threshold,
            BigDecimal spent, BigDecimal monthlyLimit, boolean emailed, boolean read, Instant createdAt) {
    }

    public record AlertsResponse(long unread, List<AlertResponse> alerts) {
    }
}
