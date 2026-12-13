package com.expensetracker.report;

import com.expensetracker.auth.AuthService;
import com.expensetracker.transaction.TxnType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.YearMonth;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** All aggregation happens in PostgreSQL; amounts are in the user's base currency. */
@Service
public class ReportService {

    private final NamedParameterJdbcTemplate jdbc;
    private final AuthService authService;

    public ReportService(NamedParameterJdbcTemplate jdbc, AuthService authService) {
        this.jdbc = jdbc;
        this.authService = authService;
    }

    public record MonthTotals(YearMonth month, BigDecimal income, BigDecimal expense, BigDecimal net) {
    }

    public record Summary(YearMonth month, String currency, BigDecimal income, BigDecimal expense, BigDecimal net,
            Double savingsRate, BigDecimal previousIncome, BigDecimal previousExpense, long transactions,
            long uncategorized, BigDecimal averageDailySpend) {
    }

    public record CategoryTotal(Long categoryId, String name, String icon, BigDecimal total, long transactions,
            double share, BigDecimal previousTotal) {
    }

    @Transactional(readOnly = true)
    public Summary summary(Long ownerId, YearMonth month) {
        String currency = authService.get(ownerId).getBaseCurrency();
        MonthTotals current = totals(ownerId, month);
        MonthTotals previous = totals(ownerId, month.minusMonths(1));
        MapSqlParameterSource p = range(ownerId, month);
        Long count = jdbc.queryForObject("SELECT count(*) FROM transactions WHERE owner_id = :owner "
                + "AND txn_date BETWEEN :start AND :end", p, Long.class);
        Long uncategorized = jdbc.queryForObject("SELECT count(*) FROM transactions WHERE owner_id = :owner "
                + "AND category_id IS NULL", p, Long.class);
        Double savingsRate = current.income().signum() == 0 ? null
                : current.net().multiply(BigDecimal.valueOf(100))
                        .divide(current.income(), 1, RoundingMode.HALF_UP).doubleValue();
        int days = month.equals(YearMonth.now()) ? java.time.LocalDate.now().getDayOfMonth() : month.lengthOfMonth();
        BigDecimal daily = current.expense().divide(BigDecimal.valueOf(Math.max(days, 1)), 2, RoundingMode.HALF_UP);
        return new Summary(month, currency, current.income(), current.expense(), current.net(), savingsRate,
                previous.income(), previous.expense(), count == null ? 0 : count,
                uncategorized == null ? 0 : uncategorized, daily);
    }

    private MonthTotals totals(Long ownerId, YearMonth month) {
        return jdbc.queryForObject("""
                SELECT COALESCE(sum(amount_base) FILTER (WHERE type = 'INCOME'), 0) AS income,
                       COALESCE(sum(amount_base) FILTER (WHERE type = 'EXPENSE'), 0) AS expense
                FROM transactions
                WHERE owner_id = :owner AND txn_date BETWEEN :start AND :end
                """, range(ownerId, month), (rs, i) -> new MonthTotals(month, rs.getBigDecimal("income"),
                rs.getBigDecimal("expense"), rs.getBigDecimal("income").subtract(rs.getBigDecimal("expense"))));
    }

    /** Totals for the last {@code months} months ending at {@code end}; months without data are zero. */
    @Transactional(readOnly = true)
    public List<MonthTotals> monthly(Long ownerId, YearMonth end, int months) {
        YearMonth start = end.minusMonths(months - 1L);
        return jdbc.query("""
                SELECT to_char(m.month, 'YYYY-MM') AS month,
                       COALESCE(sum(t.amount_base) FILTER (WHERE t.type = 'INCOME'), 0) AS income,
                       COALESCE(sum(t.amount_base) FILTER (WHERE t.type = 'EXPENSE'), 0) AS expense
                FROM generate_series(CAST(:start AS date), CAST(:endStart AS date), interval '1 month') AS m(month)
                LEFT JOIN transactions t ON t.owner_id = :owner
                     AND t.txn_date >= m.month AND t.txn_date < m.month + interval '1 month'
                GROUP BY m.month
                ORDER BY m.month
                """, new MapSqlParameterSource("owner", ownerId)
                .addValue("start", Date.valueOf(start.atDay(1))).addValue("endStart", Date.valueOf(end.atDay(1))),
                (rs, i) -> {
                    BigDecimal income = rs.getBigDecimal("income");
                    BigDecimal expense = rs.getBigDecimal("expense");
                    return new MonthTotals(YearMonth.parse(rs.getString("month")), income, expense,
                            income.subtract(expense));
                });
    }

    /** Spending (or income) per category for a month, largest first, with last month for comparison. */
    @Transactional(readOnly = true)
    public List<CategoryTotal> byCategory(Long ownerId, YearMonth month, TxnType type) {
        YearMonth prev = month.minusMonths(1);
        return jdbc.query("""
                WITH cur AS (
                    SELECT category_id, sum(amount_base) AS total, count(*) AS n
                    FROM transactions
                    WHERE owner_id = :owner AND type = :type AND txn_date BETWEEN :start AND :end
                    GROUP BY category_id
                ), prev AS (
                    SELECT category_id, sum(amount_base) AS total
                    FROM transactions
                    WHERE owner_id = :owner AND type = :type AND txn_date BETWEEN :pstart AND :pend
                    GROUP BY category_id
                )
                SELECT cur.category_id, COALESCE(c.name, 'Uncategorised') AS name, COALESCE(c.icon, '❔') AS icon,
                       cur.total, cur.n,
                       round(100.0 * cur.total / NULLIF(sum(cur.total) OVER (), 0), 1) AS share,
                       COALESCE(prev.total, 0) AS prev_total
                FROM cur
                LEFT JOIN categories c ON c.id = cur.category_id
                LEFT JOIN prev ON prev.category_id IS NOT DISTINCT FROM cur.category_id
                ORDER BY cur.total DESC
                """, new MapSqlParameterSource("owner", ownerId).addValue("type", type.name())
                .addValue("start", Date.valueOf(month.atDay(1))).addValue("end", Date.valueOf(month.atEndOfMonth()))
                .addValue("pstart", Date.valueOf(prev.atDay(1))).addValue("pend", Date.valueOf(prev.atEndOfMonth())),
                (rs, i) -> new CategoryTotal((Long) rs.getObject("category_id"), rs.getString("name"),
                        rs.getString("icon"), rs.getBigDecimal("total"), rs.getLong("n"), rs.getDouble("share"),
                        rs.getBigDecimal("prev_total")));
    }

    private static MapSqlParameterSource range(Long ownerId, YearMonth month) {
        return new MapSqlParameterSource("owner", ownerId)
                .addValue("start", Date.valueOf(month.atDay(1))).addValue("end", Date.valueOf(month.atEndOfMonth()));
    }
}
