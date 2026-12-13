package com.expensetracker.report;

import com.expensetracker.auth.AuthUtils;
import com.expensetracker.transaction.TxnType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.YearMonth;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reports")
@Validated
@Tag(name = "Reports")
public class ReportController {

    private final ReportService reports;

    public ReportController(ReportService reports) {
        this.reports = reports;
    }

    @GetMapping("/summary")
    @Operation(summary = "Income, spending, net and savings rate for a month, with last month for comparison")
    public ReportService.Summary summary(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) YearMonth month) {
        return reports.summary(AuthUtils.userId(jwt), month == null ? YearMonth.now() : month);
    }

    @GetMapping("/monthly")
    @Operation(summary = "Income and spending per month")
    public List<ReportService.MonthTotals> monthly(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) YearMonth end,
            @RequestParam(defaultValue = "12") @Min(1) @Max(36) int months) {
        return reports.monthly(AuthUtils.userId(jwt), end == null ? YearMonth.now() : end, months);
    }

    @GetMapping("/categories")
    @Operation(summary = "Totals per category for a month, largest first")
    public List<ReportService.CategoryTotal> categories(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) YearMonth month,
            @RequestParam(defaultValue = "EXPENSE") TxnType type) {
        return reports.byCategory(AuthUtils.userId(jwt), month == null ? YearMonth.now() : month, type);
    }
}
