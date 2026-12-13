package com.expensetracker.budget;

import com.expensetracker.auth.User;
import com.expensetracker.auth.UserRepository;
import com.expensetracker.budget.BudgetDtos.AlertResponse;
import com.expensetracker.budget.BudgetDtos.AlertsResponse;
import com.expensetracker.budget.BudgetDtos.BudgetStatus;
import com.expensetracker.config.AppProperties;
import com.expensetracker.transaction.TransactionsChangedEvent;
import java.sql.Date;
import java.time.Clock;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends "you've used 80% / 100% of your budget" alerts for the current month.
 *
 * <p>Runs right after any change to transactions or budgets is committed (async, so the request
 * isn't slowed down), plus hourly as a safety net. Each (budget, month, threshold) is recorded with a
 * unique constraint and {@code ON CONFLICT DO NOTHING}, so an alert fires exactly once even if
 * several triggers race or the app runs on several instances.
 */
@Service
public class BudgetAlertService {

    private static final Logger log = LoggerFactory.getLogger(BudgetAlertService.class);

    private final BudgetService budgetService;
    private final BudgetRepository budgets;
    private final UserRepository users;
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final List<Integer> thresholds;
    private final String fromAddress;
    private final String mailHost;
    private final Clock clock;

    public BudgetAlertService(BudgetService budgetService, BudgetRepository budgets, UserRepository users,
            NamedParameterJdbcTemplate jdbc, ObjectProvider<JavaMailSender> mailSender, AppProperties properties,
            @Value("${spring.mail.host:}") String mailHost) {
        this.budgetService = budgetService;
        this.budgets = budgets;
        this.users = users;
        this.jdbc = jdbc;
        this.mailSender = mailSender;
        this.thresholds = properties.alerts().thresholds().stream().sorted().toList();
        this.fromAddress = properties.alerts().fromAddress();
        this.mailHost = mailHost;
        this.clock = Clock.systemUTC();
    }

    @Async
    @TransactionalEventListener(fallbackExecution = true)
    public void onTransactionsChanged(TransactionsChangedEvent event) {
        try {
            evaluate(event.ownerId());
        } catch (RuntimeException ex) {
            log.warn("Budget check failed for user {}: {}", event.ownerId(), ex.getMessage());
        }
    }

    @Scheduled(cron = "${app.alerts.cron}")
    public void evaluateAll() {
        for (Long ownerId : budgets.findOwnersWithBudgets()) {
            try {
                evaluate(ownerId);
            } catch (RuntimeException ex) {
                log.warn("Budget check failed for user {}: {}", ownerId, ex.getMessage());
            }
        }
    }

    /** Records newly crossed thresholds for the current month and emails the highest one per budget. */
    @Transactional
    public List<AlertResponse> evaluate(Long ownerId) {
        YearMonth month = YearMonth.now(clock);
        List<AlertResponse> created = new ArrayList<>();
        for (BudgetStatus status : budgetService.forMonth(ownerId, month).budgets()) {
            AlertResponse highest = null;
            for (int threshold : thresholds) {
                if (status.percentUsed() < threshold) {
                    break;
                }
                Long id = jdbc.query("""
                        INSERT INTO budget_alerts (budget_id, owner_id, month, threshold, spent, monthly_limit)
                        VALUES (:budget, :owner, :month, :threshold, :spent, :limit)
                        ON CONFLICT (budget_id, month, threshold) DO NOTHING
                        RETURNING id
                        """, new MapSqlParameterSource("budget", status.id()).addValue("owner", ownerId)
                        .addValue("month", Date.valueOf(month.atDay(1))).addValue("threshold", threshold)
                        .addValue("spent", status.spent()).addValue("limit", status.monthlyLimit()),
                        rs -> rs.next() ? rs.getLong(1) : null);
                if (id != null) {
                    highest = new AlertResponse(id, status.id(), status.name(), month, threshold, status.spent(),
                            status.monthlyLimit(), false, false, null);
                    created.add(highest);
                }
            }
            if (highest != null) {
                log.info("Budget alert: user {} '{}' reached {}%", ownerId, status.name(), highest.threshold());
                if (email(ownerId, status, highest)) {
                    jdbc.update("UPDATE budget_alerts SET emailed = TRUE WHERE id = :id", Map.of("id", highest.id()));
                }
            }
        }
        return created;
    }

    private boolean email(Long ownerId, BudgetStatus status, AlertResponse alert) {
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null || mailHost == null || mailHost.isBlank()) {
            return false;
        }
        User user = users.findById(ownerId).orElse(null);
        if (user == null || !user.isEmailAlerts()) {
            return false;
        }
        String currency = user.getBaseCurrency();
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromAddress);
            message.setTo(user.getEmail());
            message.setSubject((alert.threshold() >= 100 ? "Over budget: " : "Budget warning: ") + status.name()
                    + " at " + Math.round(status.percentUsed()) + "%");
            message.setText("Hi " + user.getDisplayName() + ",\n\nYou've spent " + status.spent() + " " + currency
                    + " of your " + status.monthlyLimit() + " " + currency + " " + status.name() + " budget for "
                    + alert.month() + " (" + status.percentUsed() + "%)."
                    + (status.projected() != null ? "\nAt this pace you'll spend about " + status.projected() + " "
                            + currency + " by the end of the month." : "")
                    + "\n\n— Smart Expense Tracker\n(Turn these emails off in Settings.)");
            sender.send(message);
            return true;
        } catch (RuntimeException ex) {
            log.warn("Could not email budget alert to user {}: {}", ownerId, ex.getMessage());
            return false;
        }
    }

    @Transactional(readOnly = true)
    public AlertsResponse list(Long ownerId) {
        List<AlertResponse> alerts = jdbc.query("""
                SELECT a.id, a.budget_id, a.month, a.threshold, a.spent, a.monthly_limit, a.emailed, a.read,
                       a.created_at, COALESCE(c.name, 'All spending') AS name
                FROM budget_alerts a
                JOIN budgets b ON b.id = a.budget_id
                LEFT JOIN categories c ON c.id = b.category_id
                WHERE a.owner_id = :owner
                ORDER BY a.created_at DESC, a.threshold DESC
                LIMIT 30
                """, Map.of("owner", ownerId), (rs, i) -> new AlertResponse(rs.getLong("id"), rs.getLong("budget_id"),
                rs.getString("name"), YearMonth.from(rs.getDate("month").toLocalDate()), rs.getInt("threshold"),
                rs.getBigDecimal("spent"), rs.getBigDecimal("monthly_limit"), rs.getBoolean("emailed"),
                rs.getBoolean("read"), rs.getTimestamp("created_at").toInstant()));
        long unread = alerts.stream().filter(a -> !a.read()).count();
        return new AlertsResponse(unread, alerts);
    }

    @Transactional
    public void markAllRead(Long ownerId) {
        jdbc.update("UPDATE budget_alerts SET read = TRUE WHERE owner_id = :owner AND NOT read", Map.of("owner", ownerId));
    }
}
