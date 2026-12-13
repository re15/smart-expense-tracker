package com.expensetracker.settings;

import com.expensetracker.auth.AuthDtos;
import com.expensetracker.auth.AuthService;
import com.expensetracker.auth.User;
import com.expensetracker.budget.Budget;
import com.expensetracker.budget.BudgetRepository;
import com.expensetracker.fx.FxService;
import com.expensetracker.transaction.Transaction;
import com.expensetracker.transaction.TransactionRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SettingsService {

    private static final Logger log = LoggerFactory.getLogger(SettingsService.class);

    private final AuthService authService;
    private final TransactionRepository transactions;
    private final BudgetRepository budgets;
    private final FxService fx;

    public SettingsService(AuthService authService, TransactionRepository transactions, BudgetRepository budgets,
            FxService fx) {
        this.authService = authService;
        this.transactions = transactions;
        this.budgets = budgets;
        this.fx = fx;
    }

    /**
     * Changing the base currency re-converts every transaction at its own date's rate (one rate
     * lookup per original currency) and budget limits at today's rate. All or nothing: if rates are
     * unavailable nothing changes.
     */
    @Transactional
    public AuthDtos.UserResponse update(Long userId, AuthDtos.SettingsRequest request) {
        User user = authService.get(userId);
        if (request.displayName() != null && !request.displayName().isBlank()) {
            user.setDisplayName(request.displayName().trim());
        }
        if (request.emailAlerts() != null) {
            user.setEmailAlerts(request.emailAlerts());
        }
        if (request.baseCurrency() != null) {
            String newBase = fx.requireSupported(request.baseCurrency());
            String oldBase = user.getBaseCurrency();
            if (!newBase.equals(oldBase)) {
                List<Transaction> all = transactions.findByOwnerId(userId);
                Map<String, List<Transaction>> byCurrency = all.stream()
                        .collect(Collectors.groupingBy(Transaction::getCurrency));
                byCurrency.forEach((currency, list) -> {
                    Map<LocalDate, BigDecimal> rates = fx.rates(currency, newBase,
                            list.stream().map(Transaction::getDate).collect(Collectors.toSet()));
                    for (Transaction t : list) {
                        BigDecimal rate = rates.get(t.getDate());
                        t.setFxRate(rate);
                        t.setAmountBase(FxService.convert(t.getAmount(), rate));
                    }
                });
                BigDecimal today = fx.rate(oldBase, newBase, LocalDate.now());
                for (Budget b : budgets.findByOwnerId(userId)) {
                    b.setMonthlyLimit(b.getMonthlyLimit().multiply(today).setScale(0, RoundingMode.HALF_UP)
                            .max(BigDecimal.ONE).setScale(2));
                }
                user.setBaseCurrency(newBase);
                log.info("User {} switched base currency {} -> {} ({} transactions re-converted)", userId, oldBase,
                        newBase, all.size());
            }
        }
        return AuthDtos.UserResponse.from(user);
    }
}
