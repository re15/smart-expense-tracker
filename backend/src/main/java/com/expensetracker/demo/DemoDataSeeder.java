package com.expensetracker.demo;

import com.expensetracker.auth.AuthDtos;
import com.expensetracker.auth.AuthService;
import com.expensetracker.auth.UserRepository;
import com.expensetracker.budget.BudgetAlertService;
import com.expensetracker.budget.BudgetDtos;
import com.expensetracker.budget.BudgetService;
import com.expensetracker.category.CategoryRepository;
import com.expensetracker.imports.ColumnMapping;
import com.expensetracker.imports.ImportService;
import com.expensetracker.transaction.TransactionDtos;
import com.expensetracker.transaction.TransactionService;
import com.expensetracker.transaction.TxnType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Random;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Creates a demo account with a year of synthetic (made-up) transactions. The history is
 * imported through the real CSV pipeline, so the demo shows rule-based categorisation, foreign
 * currencies converted at historical rates, a duplicate to review and a few uncategorised merchants.
 */
@Component
@ConditionalOnProperty(prefix = "app.demo", name = "enabled", havingValue = "true")
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    public static final String DEMO_EMAIL = "demo@expensetracker.dev";
    public static final String DEMO_PASSWORD = "demo1234";

    private final UserRepository users;
    private final AuthService authService;
    private final ImportService importService;
    private final TransactionService transactionService;
    private final BudgetService budgetService;
    private final BudgetAlertService alertService;
    private final CategoryRepository categories;
    private final Random random = new Random(42);
    private StringBuilder csv;

    public DemoDataSeeder(UserRepository users, AuthService authService, ImportService importService,
            TransactionService transactionService, BudgetService budgetService, BudgetAlertService alertService,
            CategoryRepository categories) {
        this.users = users;
        this.authService = authService;
        this.importService = importService;
        this.transactionService = transactionService;
        this.budgetService = budgetService;
        this.alertService = alertService;
        this.categories = categories;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (users.existsByEmailIgnoreCase(DEMO_EMAIL)) {
            return;
        }
        Long userId = authService.register(new AuthDtos.RegisterRequest(DEMO_EMAIL, DEMO_PASSWORD, "Alex Demo", "EUR"))
                .user().id();
        LocalDate today = LocalDate.now();
        YearMonth current = YearMonth.from(today);
        YearMonth first = current.minusMonths(11);

        csv = new StringBuilder("Date,Description,Amount,Currency\n");
        for (YearMonth m = first; m.isBefore(current); m = m.plusMonths(1)) {
            month(m, m.atEndOfMonth(), m.equals(current.minusMonths(3)) || m.equals(current.minusMonths(8)));
        }
        // The current month up to yesterday comes from the "bank"; today is added by hand below.
        if (today.getDayOfMonth() > 1) {
            month(current, today.minusDays(1), false);
        }
        // Make sure this month has some transport and shopping too.
        add(current.atDay(2), today.minusDays(1), "UBER *TRIP HELP.UBER.COM", "-18.40", "EUR");
        add(current.atDay(6), today.minusDays(1), "IKEA BERLIN TEMPELHOF", "-64.90", "EUR");
        add(current.atDay(8), today.minusDays(1), "SHELL 0412 FUEL", "-52.10", "EUR");
        // A double-charged grocery shop, to show up on the duplicates page.
        LocalDate dup = today.minusDays(Math.min(9, today.getDayOfMonth() - 1L)).isBefore(current.atDay(1))
                ? current.minusMonths(1).atDay(18) : today.minusDays(Math.min(9, today.getDayOfMonth() - 1L));
        row(dup, "REWE MARKT 0815 BERLIN", "-63.40", "EUR");
        row(dup, "REWE MARKT 0815 BERLIN", "-63.40", "EUR");

        try {
            ImportService.ImportResult result = importService.importFile(userId, "bank-export-demo.csv",
                    csv.toString().getBytes(StandardCharsets.UTF_8),
                    new ColumnMapping("Date", "Description", "Amount", null, null, "Currency", "yyyy-MM-dd", false,
                            false, null), false);
            log.info("Demo import: {} imported, {} failed (failures are usually foreign-currency rows "
                    + "when the exchange-rate API is unreachable)", result.imported(), result.failed());
        } catch (RuntimeException ex) {
            log.warn("Demo import failed: {}", ex.getMessage());
        }

        manual(userId, today, "Lunch with team at Cafe Einstein", "-46.80", "EUR", "Eating out");
        manual(userId, today, "Concert tickets", "-89.00", "EUR", "Entertainment");

        budget(userId, null, "2600");
        budget(userId, "Groceries", "420");
        budget(userId, "Eating out", "160");
        budget(userId, "Transport", "120");
        budget(userId, "Shopping", "220");
        budget(userId, "Subscriptions", "40");
        alertService.evaluate(userId);
        log.info("Demo data created: log in with {} / {}", DEMO_EMAIL, DEMO_PASSWORD);
    }

    private void month(YearMonth m, LocalDate until, boolean londonTrip) {
        LocalDate payday = firstWorkingDay(m);
        add(payday, until, "PAYROLL ACME GMBH SALARY " + m, "3850.00", "EUR");
        add(m.atDay(1), until, "SEPA DD LANDLORD RENT FLAT 4B", "-1150.00", "EUR");
        add(m.atDay(3), until, "VATTENFALL ENERGY DD " + m.getMonthValue(), neg(58, 92), "EUR");
        add(m.atDay(5), until, "VODAFONE BROADBAND", "-39.99", "EUR");
        add(m.atDay(7), until, "NETFLIX.COM", "-13.99", "EUR");
        add(m.atDay(9), until, "SPOTIFY P1A2B3", "-10.99", "EUR");
        add(m.atDay(11), until, "GITHUB INC SPONSORS", "-4.00", "USD");
        add(m.atDay(12), until, "FITNESS FIRST BERLIN", "-29.90", "EUR");
        add(m.atEndOfMonth(), until, "INTEREST CREDIT", "+" + String.format("%.2f", 1.5 + random.nextDouble() * 2), "EUR");
        if (m.getMonthValue() % 2 == 0) {
            add(m.atDay(20), until, "UPWORK INVOICE " + (1000 + m.getMonthValue()), "+" + (450 + random.nextInt(400)), "USD");
        }
        String[] grocers = {"LIDL DIENSTLEISTUNG", "REWE MARKT 0815 BERLIN", "ALDI SUED 112", "EDEKA CENTER"};
        String[] food = {"STARBUCKS 1234 BERLIN", "PIZZA NAPOLI", "DELIVEROO ORDER", "BURGER KING 552", "CAFE EINSTEIN"};
        String[] uncategorised = {"BVG TICKET APP", "APOTHEKE AM MARKT", "DM DROGERIE 77"};
        for (int day = 1; day <= m.lengthOfMonth(); day++) {
            LocalDate d = m.atDay(day);
            if (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.WEDNESDAY) {
                add(d, until, pick(grocers), neg(22, 88), "EUR");
            }
            if (random.nextDouble() < 0.2) {
                add(d, until, pick(food), neg(6, 38), "EUR");
            }
            if (random.nextDouble() < 0.12) {
                add(d, until, random.nextBoolean() ? "UBER *TRIP HELP.UBER.COM" : "SHELL 0412 FUEL", neg(9, 55), "EUR");
            }
            if (random.nextDouble() < 0.08) {
                add(d, until, pick(uncategorised), neg(3, 25), "EUR");
            }
            if (random.nextDouble() < 0.05) {
                add(d, until, random.nextBoolean() ? "AMAZON EU MARKETPLACE" : "IKEA BERLIN TEMPELHOF", neg(15, 140), "EUR");
            }
            if (random.nextDouble() < 0.03) {
                add(d, until, random.nextBoolean() ? "CINEMAXX POTSDAMER" : "STEAM GAMES", neg(9, 45), "EUR");
            }
        }
        if (londonTrip) {
            LocalDate start = m.atDay(14);
            add(start.minusDays(20), until, "RYANAIR BER-STN", "-148.00", "EUR");
            add(start, until, "BOOKING.COM LONDON HOTEL", "-320.00", "GBP");
            for (int i = 0; i < 4; i++) {
                add(start.plusDays(i), until, "TFL TRAVEL CHARGE", neg(5, 9), "GBP");
                add(start.plusDays(i), until, "PRET A MANGER LONDON", neg(6, 14), "GBP");
            }
            add(start.plusDays(2), until, "BRITISH MUSEUM SHOP", "-24.50", "GBP");
        }
    }

    private void add(LocalDate date, LocalDate until, String description, String amount, String currency) {
        if (!date.isAfter(until)) {
            row(date, description, amount, currency);
        }
    }

    private void row(LocalDate date, String description, String amount, String currency) {
        csv.append(date).append(',').append('"').append(description).append('"').append(',').append(amount)
                .append(',').append(currency).append('\n');
    }

    private String neg(int min, int max) {
        return "-" + BigDecimal.valueOf(min + random.nextDouble() * (max - min)).setScale(2, RoundingMode.HALF_UP);
    }

    private String pick(String[] options) {
        return options[random.nextInt(options.length)];
    }

    private static LocalDate firstWorkingDay(YearMonth m) {
        LocalDate d = m.atDay(1);
        while (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) {
            d = d.plusDays(1);
        }
        return d;
    }

    private void manual(Long userId, LocalDate date, String description, String amount, String currency,
            String category) {
        Long categoryId = categories.findByOwnerIdAndKindAndNameIgnoreCase(userId, TxnType.EXPENSE, category)
                .map(c -> c.getId()).orElse(null);
        transactionService.create(userId, new TransactionDtos.TransactionRequest(date, description, TxnType.EXPENSE,
                new BigDecimal(amount).abs(), currency, categoryId, null));
    }

    private void budget(Long userId, String category, String limit) {
        Long categoryId = category == null ? null
                : categories.findByOwnerIdAndKindAndNameIgnoreCase(userId, TxnType.EXPENSE, category)
                        .map(c -> c.getId()).orElseThrow();
        budgetService.create(userId, new BudgetDtos.BudgetRequest(categoryId, new BigDecimal(limit)));
    }
}
