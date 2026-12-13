package com.expensetracker.budget;

import com.expensetracker.auth.AuthUtils;
import com.expensetracker.budget.BudgetDtos.AlertsResponse;
import com.expensetracker.budget.BudgetDtos.BudgetRequest;
import com.expensetracker.budget.BudgetDtos.BudgetStatus;
import com.expensetracker.budget.BudgetDtos.MonthBudgets;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.YearMonth;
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
@Tag(name = "Budgets and alerts")
public class BudgetController {

    private final BudgetService budgets;
    private final BudgetAlertService alerts;

    public BudgetController(BudgetService budgets, BudgetAlertService alerts) {
        this.budgets = budgets;
        this.alerts = alerts;
    }

    @GetMapping("/budgets")
    @Operation(summary = "Budgets with spending for a month (default: current), incl. month-end projection")
    public MonthBudgets list(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) YearMonth month) {
        return budgets.forMonth(AuthUtils.userId(jwt), month == null ? YearMonth.now() : month);
    }

    @PostMapping("/budgets")
    @ResponseStatus(HttpStatus.CREATED)
    public BudgetStatus create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody BudgetRequest request) {
        return budgets.create(AuthUtils.userId(jwt), request);
    }

    @PutMapping("/budgets/{id}")
    public BudgetStatus update(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @Valid @RequestBody BudgetRequest request) {
        return budgets.update(AuthUtils.userId(jwt), id, request);
    }

    @DeleteMapping("/budgets/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        budgets.delete(AuthUtils.userId(jwt), id);
    }

    @GetMapping("/alerts")
    @Operation(summary = "Budget alerts (80% and 100% thresholds), newest first")
    public AlertsResponse alerts(@AuthenticationPrincipal Jwt jwt) {
        return alerts.list(AuthUtils.userId(jwt));
    }

    @PostMapping("/alerts/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@AuthenticationPrincipal Jwt jwt) {
        alerts.markAllRead(AuthUtils.userId(jwt));
    }
}
