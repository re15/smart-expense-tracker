package com.expensetracker.budget;

import com.expensetracker.auth.AuthService;
import com.expensetracker.budget.BudgetDtos.BudgetRequest;
import com.expensetracker.budget.BudgetDtos.BudgetStatus;
import com.expensetracker.budget.BudgetDtos.Level;
import com.expensetracker.budget.BudgetDtos.MonthBudgets;
import com.expensetracker.category.Category;
import com.expensetracker.category.CategoryService;
import com.expensetracker.common.BadRequestException;
import com.expensetracker.common.ConflictException;
import com.expensetracker.common.NotFoundException;
import com.expensetracker.transaction.TransactionsChangedEvent;
import com.expensetracker.transaction.TxnType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BudgetService {

    static final double WARNING_PERCENT = 80.0;

    private final BudgetRepository budgets;
    private final CategoryService categoryService;
    private final AuthService authService;
    private final NamedParameterJdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    @Autowired
    public BudgetService(BudgetRepository budgets, CategoryService categoryService, AuthService authService,
            NamedParameterJdbcTemplate jdbc, ApplicationEventPublisher events) {
        this(budgets, categoryService, authService, jdbc, events, Clock.systemUTC());
    }

    BudgetService(BudgetRepository budgets, CategoryService categoryService, AuthService authService,
            NamedParameterJdbcTemplate jdbc, ApplicationEventPublisher events, Clock clock) {
        this.budgets = budgets;
        this.categoryService = categoryService;
        this.authService = authService;
        this.jdbc = jdbc;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public MonthBudgets forMonth(Long ownerId, YearMonth month) {
        String currency = authService.get(ownerId).getBaseCurrency();
        YearMonth current = YearMonth.now(clock);
        int daysInMonth = month.lengthOfMonth();
        int elapsed = month.equals(current) ? LocalDate.now(clock).getDayOfMonth()
                : month.isBefore(current) ? daysInMonth : 0;

        Map<Long, BigDecimal> spentByCategory = spending(ownerId, month);
        Map<Long, BigDecimal> usualRest = month.equals(current) ? usualRestOfMonth(ownerId, month, elapsed) : null;
        BigDecimal usualRestTotal = usualRest == null ? null
                : usualRest.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal total = spentByCategory.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<Long, Category> cats = new HashMap<>();
        List<BudgetStatus> statuses = budgets.findByOwnerId(ownerId).stream()
                .map(b -> {
                    String name = "All spending";
                    String icon = "📊";
                    if (b.getCategoryId() != null) {
                        Category c = cats.computeIfAbsent(b.getCategoryId(), id -> categoryService.get(ownerId, id));
                        name = c.getName();
                        icon = c.getIcon();
                    }
                    BigDecimal spent = b.getCategoryId() == null ? total
                            : spentByCategory.getOrDefault(b.getCategoryId(), BigDecimal.ZERO);
                    BigDecimal rest = usualRest == null ? null : b.getCategoryId() == null ? usualRestTotal
                            : usualRest.getOrDefault(b.getCategoryId(), BigDecimal.ZERO);
                    return status(b, name, icon, spent, month.equals(current) ? elapsed : 0, daysInMonth,
                            usualRest == null || usualRest.isEmpty() ? null : rest);
                })
                .sorted(Comparator.comparing((BudgetStatus s) -> s.categoryId() != null)
                        .thenComparing(Comparator.comparingDouble(BudgetStatus::percentUsed).reversed()))
                .toList();
        return new MonthBudgets(month, currency, elapsed, daysInMonth, statuses);
    }

    /** Expense totals per category (base currency) for a month; uncategorised spending is under key 0. */
    Map<Long, BigDecimal> spending(Long ownerId, YearMonth month) {
        Map<Long, BigDecimal> out = new HashMap<>();
        jdbc.query("""
                SELECT COALESCE(category_id, 0) AS category_id, sum(amount_base) AS spent
                FROM transactions
                WHERE owner_id = :owner AND type = 'EXPENSE' AND txn_date BETWEEN :start AND :end
                GROUP BY COALESCE(category_id, 0)
                """, new MapSqlParameterSource("owner", ownerId)
                .addValue("start", Date.valueOf(month.atDay(1))).addValue("end", Date.valueOf(month.atEndOfMonth())),
                rs -> {
                    out.put(rs.getLong("category_id"), rs.getBigDecimal("spent"));
                });
        return out;
    }

    /**
     * What the user typically spends in the rest of the month (days after {@code elapsedDay}), averaged
     * over the previous 3 months that have data. This copes with lumpy spending: rent paid on the 1st
     * isn't projected forward again, unlike a straight-line pace. Empty map = no history.
     */
    Map<Long, BigDecimal> usualRestOfMonth(Long ownerId, YearMonth month, int elapsedDay) {
        MapSqlParameterSource p = new MapSqlParameterSource("owner", ownerId)
                .addValue("histStart", Date.valueOf(month.minusMonths(3).atDay(1)))
                .addValue("curStart", Date.valueOf(month.atDay(1)))
                .addValue("day", elapsedDay);
        Integer months = jdbc.queryForObject("""
                SELECT count(DISTINCT date_trunc('month', txn_date)) FROM transactions
                WHERE owner_id = :owner AND txn_date >= :histStart AND txn_date < :curStart
                """, p, Integer.class);
        Map<Long, BigDecimal> out = new HashMap<>();
        if (months == null || months == 0) {
            return out;
        }
        jdbc.query("""
                SELECT COALESCE(category_id, 0) AS category_id, sum(amount_base) AS total
                FROM transactions
                WHERE owner_id = :owner AND type = 'EXPENSE' AND txn_date >= :histStart AND txn_date < :curStart
                  AND extract(day FROM txn_date) > :day
                GROUP BY COALESCE(category_id, 0)
                """, p, rs -> {
                    out.put(rs.getLong("category_id"),
                            rs.getBigDecimal("total").divide(BigDecimal.valueOf(months), 2, RoundingMode.HALF_UP));
                });
        if (out.isEmpty()) {
            out.put(-1L, BigDecimal.ZERO); // history exists but nothing is usually spent later in the month
        }
        return out;
    }

    static BudgetStatus status(Budget b, String name, String icon, BigDecimal spent, int daysElapsed, int daysInMonth) {
        return status(b, name, icon, spent, daysElapsed, daysInMonth, null);
    }

    /**
     * @param usualRest typical spending for the remaining days (from history); null = no history, so
     *                  fall back to extrapolating the current pace in a straight line
     */
    static BudgetStatus status(Budget b, String name, String icon, BigDecimal spent, int daysElapsed, int daysInMonth,
            BigDecimal usualRest) {
        BigDecimal limit = b.getMonthlyLimit();
        double percent = spent.multiply(BigDecimal.valueOf(100)).divide(limit, 1, RoundingMode.HALF_UP).doubleValue();
        BigDecimal projected = null;
        Level projectedLevel = null;
        if (daysElapsed > 0) {
            projected = usualRest != null ? spent.add(usualRest)
                    : spent.multiply(BigDecimal.valueOf(daysInMonth))
                            .divide(BigDecimal.valueOf(daysElapsed), 2, RoundingMode.HALF_UP);
            projectedLevel = level(projected.multiply(BigDecimal.valueOf(100)).divide(limit, 1, RoundingMode.HALF_UP)
                    .doubleValue());
        }
        return new BudgetStatus(b.getId(), b.getCategoryId(), name, icon, limit, spent, limit.subtract(spent),
                percent, level(percent), projected, projectedLevel);
    }

    static Level level(double percent) {
        return percent >= 100 ? Level.OVER : percent >= WARNING_PERCENT ? Level.WARNING : Level.OK;
    }

    @Transactional
    public BudgetStatus create(Long ownerId, BudgetRequest request) {
        if (request.categoryId() == null) {
            if (budgets.existsByOwnerIdAndCategoryIdIsNull(ownerId)) {
                throw new ConflictException("You already have an overall budget; edit it instead");
            }
        } else {
            Category c = categoryService.get(ownerId, request.categoryId());
            if (c.getKind() != TxnType.EXPENSE) {
                throw new BadRequestException("Budgets can only be set on expense categories");
            }
            if (budgets.existsByOwnerIdAndCategoryId(ownerId, c.getId())) {
                throw new ConflictException("\"" + c.getName() + "\" already has a budget; edit it instead");
            }
        }
        Budget b = budgets.save(new Budget(ownerId, request.categoryId(), request.monthlyLimit()));
        events.publishEvent(new TransactionsChangedEvent(ownerId));
        return findStatus(ownerId, b.getId());
    }

    @Transactional
    public BudgetStatus update(Long ownerId, Long id, BudgetRequest request) {
        Budget b = get(ownerId, id);
        b.setMonthlyLimit(request.monthlyLimit());
        budgets.flush();
        events.publishEvent(new TransactionsChangedEvent(ownerId));
        return findStatus(ownerId, id);
    }

    @Transactional
    public void delete(Long ownerId, Long id) {
        budgets.delete(get(ownerId, id));
    }

    private BudgetStatus findStatus(Long ownerId, Long id) {
        return forMonth(ownerId, YearMonth.now(clock)).budgets().stream().filter(s -> s.id().equals(id))
                .findFirst().orElseThrow();
    }

    private Budget get(Long ownerId, Long id) {
        return budgets.findByIdAndOwnerId(id, ownerId)
                .orElseThrow(() -> new NotFoundException("Budget " + id + " not found"));
    }
}
