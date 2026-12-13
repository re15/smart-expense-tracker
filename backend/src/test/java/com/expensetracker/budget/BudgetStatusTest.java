package com.expensetracker.budget;

import static org.assertj.core.api.Assertions.assertThat;

import com.expensetracker.budget.BudgetDtos.BudgetStatus;
import com.expensetracker.budget.BudgetDtos.Level;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class BudgetStatusTest {

    private final Budget budget = new Budget(1L, 5L, new BigDecimal("400.00"));

    @Test
    void levelsAtEightyAndHundredPercent() {
        assertThat(BudgetService.level(79.9)).isEqualTo(Level.OK);
        assertThat(BudgetService.level(80)).isEqualTo(Level.WARNING);
        assertThat(BudgetService.level(100)).isEqualTo(Level.OVER);
    }

    @Test
    void pastMonthHasNoProjection() {
        BudgetStatus s = BudgetService.status(budget, "Groceries", "🛒", new BigDecimal("420.00"), 0, 31);
        assertThat(s.percentUsed()).isEqualTo(105.0);
        assertThat(s.level()).isEqualTo(Level.OVER);
        assertThat(s.remaining()).isEqualByComparingTo("-20.00");
        assertThat(s.projected()).isNull();
    }

    @Test
    void projectsFromUsualRestOfMonthWhenHistoryExists() {
        // 150 spent by day 10; usually 180 more in days 11-30
        BudgetStatus s = BudgetService.status(budget, "Groceries", "🛒", new BigDecimal("150.00"), 10, 30,
                new BigDecimal("180.00"));
        assertThat(s.projected()).isEqualByComparingTo("330.00");
        assertThat(s.projectedLevel()).isEqualTo(Level.WARNING);
    }

    @Test
    void fallsBackToStraightLinePaceWithoutHistory() {
        BudgetStatus s = BudgetService.status(budget, "Groceries", "🛒", new BigDecimal("150.00"), 10, 30);
        assertThat(s.projected()).isEqualByComparingTo("450.00");
        assertThat(s.projectedLevel()).isEqualTo(Level.OVER);
    }
}
