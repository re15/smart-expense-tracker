package com.expensetracker.category;

import com.expensetracker.auth.User;
import com.expensetracker.category.CategoryDtos.CategoryRequest;
import com.expensetracker.category.CategoryDtos.CategoryResponse;
import com.expensetracker.category.CategoryDtos.RuleRequest;
import com.expensetracker.category.CategoryDtos.RuleResponse;
import com.expensetracker.common.BadRequestException;
import com.expensetracker.common.ConflictException;
import com.expensetracker.common.NotFoundException;
import com.expensetracker.transaction.TxnType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CategoryService {

    private static final Logger log = LoggerFactory.getLogger(CategoryService.class);

    /** Starter categories with keywords that cover common merchants. Users can edit all of them. */
    private static final Map<String, String[]> DEFAULT_EXPENSES = new LinkedHashMap<>();
    private static final Map<String, String[]> DEFAULT_INCOME = new LinkedHashMap<>();

    static {
        DEFAULT_EXPENSES.put("🛒 Groceries", new String[] {"tesco", "lidl", "aldi", "sainsbury", "carrefour",
            "rewe", "edeka", "albert heijn", "whole foods", "trader joe", "walmart", "grocery", "supermarket",
            "mercadona", "big bazaar", "dmart"});
        DEFAULT_EXPENSES.put("🍽️ Eating out", new String[] {"restaurant", "cafe", "coffee", "starbucks",
            "mcdonalds", "burger king", "kfc", "pizza", "deliveroo", "uber eats", "just eat", "swiggy", "zomato",
            "doordash", "pret", "costa"});
        DEFAULT_EXPENSES.put("🚌 Transport", new String[] {"uber", "lyft", "bolt", "taxi", "metro", "tfl",
            "railway", "train", "bus", "shell", "bp", "esso", "fuel", "petrol", "parking", "ola"});
        DEFAULT_EXPENSES.put("🏠 Rent & bills", new String[] {"rent", "landlord", "electricity", "energy",
            "water", "gas bill", "council tax", "internet", "broadband", "vodafone", "mobile bill", "insurance"});
        DEFAULT_EXPENSES.put("📺 Subscriptions", new String[] {"netflix", "spotify", "disney", "amazon prime",
            "youtube premium", "apple com bill", "icloud", "github", "adobe", "chatgpt", "hotstar"});
        DEFAULT_EXPENSES.put("🛍️ Shopping", new String[] {"amazon", "ikea", "zara", "h m", "primark",
            "decathlon", "flipkart", "myntra", "ebay", "etsy"});
        DEFAULT_EXPENSES.put("🎬 Entertainment", new String[] {"cinema", "steam", "playstation", "ticketmaster",
            "concert", "theatre", "bookmyshow"});
        DEFAULT_EXPENSES.put("💊 Health", new String[] {"pharmacy", "boots", "doctor", "dentist", "hospital",
            "gym", "fitness", "apollo"});
        DEFAULT_EXPENSES.put("✈️ Travel", new String[] {"airbnb", "booking com", "hotel", "ryanair", "easyjet",
            "lufthansa", "airways", "airlines", "expedia", "indigo"});
        DEFAULT_EXPENSES.put("📦 Other", new String[] {});
        DEFAULT_INCOME.put("💼 Salary", new String[] {"salary", "payroll", "wages"});
        DEFAULT_INCOME.put("🧑‍💻 Freelance", new String[] {"invoice", "upwork", "fiverr", "freelance"});
        DEFAULT_INCOME.put("🏦 Interest & refunds", new String[] {"interest", "refund", "cashback", "dividend"});
        DEFAULT_INCOME.put("💰 Other income", new String[] {});
    }

    private final CategoryRepository categories;
    private final CategoryRuleRepository rules;
    private final NamedParameterJdbcTemplate jdbc;

    public CategoryService(CategoryRepository categories, CategoryRuleRepository rules,
            NamedParameterJdbcTemplate jdbc) {
        this.categories = categories;
        this.rules = rules;
        this.jdbc = jdbc;
    }

    @Transactional
    public void createDefaults(User user) {
        createDefaults(user.getId(), DEFAULT_EXPENSES, TxnType.EXPENSE);
        createDefaults(user.getId(), DEFAULT_INCOME, TxnType.INCOME);
    }

    private void createDefaults(Long ownerId, Map<String, String[]> defaults, TxnType kind) {
        defaults.forEach((label, keywords) -> {
            int space = label.indexOf(' ');
            Category category = categories.save(
                    new Category(ownerId, label.substring(space + 1), kind, label.substring(0, space)));
            for (String keyword : keywords) {
                rules.save(new CategoryRule(ownerId, category.getId(), Categorizer.normalize(keyword)));
            }
        });
    }

    // ---- categories ----

    @Transactional(readOnly = true)
    public List<CategoryResponse> list(Long ownerId) {
        Map<Long, Long> counts = new HashMap<>();
        jdbc.query("SELECT category_id, count(*) AS n FROM transactions WHERE owner_id = :owner "
                        + "AND category_id IS NOT NULL GROUP BY category_id",
                Map.of("owner", ownerId), rs -> {
                    counts.put(rs.getLong("category_id"), rs.getLong("n"));
                });
        return categories.findByOwnerIdOrderByKindAscNameAsc(ownerId).stream()
                .map(c -> new CategoryResponse(c.getId(), c.getName(), c.getKind(), c.getIcon(),
                        counts.getOrDefault(c.getId(), 0L)))
                .toList();
    }

    @Transactional
    public CategoryResponse create(Long ownerId, CategoryRequest request) {
        String name = request.name().trim();
        if (categories.existsByOwnerIdAndKindAndNameIgnoreCase(ownerId, request.kind(), name)) {
            throw new ConflictException("You already have a category called \"" + name + "\"");
        }
        Category c = categories.save(new Category(ownerId, name, request.kind(), iconOrDefault(request.icon())));
        return new CategoryResponse(c.getId(), c.getName(), c.getKind(), c.getIcon(), 0);
    }

    @Transactional
    public CategoryResponse update(Long ownerId, Long id, CategoryRequest request) {
        Category c = get(ownerId, id);
        String name = request.name().trim();
        if (!c.getName().equalsIgnoreCase(name)
                && categories.existsByOwnerIdAndKindAndNameIgnoreCase(ownerId, c.getKind(), name)) {
            throw new ConflictException("You already have a category called \"" + name + "\"");
        }
        if (request.kind() != c.getKind()) {
            throw new BadRequestException("A category's type (income or expense) cannot be changed");
        }
        c.setName(name);
        c.setIcon(iconOrDefault(request.icon()));
        return list(ownerId).stream().filter(r -> r.id().equals(id)).findFirst().orElseThrow();
    }

    /** Transactions in the category become uncategorised; its rules and budget are removed. */
    @Transactional
    public void delete(Long ownerId, Long id) {
        categories.delete(get(ownerId, id));
    }

    public Category get(Long ownerId, Long id) {
        return categories.findByIdAndOwnerId(id, ownerId)
                .orElseThrow(() -> new NotFoundException("Category " + id + " not found"));
    }

    private static String iconOrDefault(String icon) {
        return icon == null || icon.isBlank() ? "🏷️" : icon.strip();
    }

    // ---- rules ----

    @Transactional(readOnly = true)
    public Categorizer categorizer(Long ownerId) {
        return new Categorizer(rules.findByOwnerIdOrderByKeywordAsc(ownerId).stream()
                .map(r -> new Categorizer.Rule(r.getCategoryId(), r.getKeyword()))
                .toList());
    }

    @Transactional(readOnly = true)
    public List<RuleResponse> listRules(Long ownerId) {
        Map<Long, Category> byId = new HashMap<>();
        categories.findByOwnerIdOrderByKindAscNameAsc(ownerId).forEach(c -> byId.put(c.getId(), c));
        List<CategoryRule> all = rules.findByOwnerIdOrderByKeywordAsc(ownerId);
        Map<Long, Long> matches = countMatches(ownerId, all);
        List<RuleResponse> out = new ArrayList<>();
        for (CategoryRule r : all) {
            Category c = byId.get(r.getCategoryId());
            out.add(new RuleResponse(r.getId(), r.getKeyword(), r.getCategoryId(), c.getName(), c.getIcon(),
                    matches.getOrDefault(r.getId(), 0L)));
        }
        return out;
    }

    /** How many of the user's transactions each rule would win for, computed in one pass in memory. */
    private Map<Long, Long> countMatches(Long ownerId, List<CategoryRule> all) {
        Map<String, Long> ruleIdByKeyword = new HashMap<>();
        all.forEach(r -> ruleIdByKeyword.put(r.getKeyword(), r.getId()));
        Categorizer categorizer = new Categorizer(all.stream()
                .map(r -> new Categorizer.Rule(r.getCategoryId(), r.getKeyword())).toList());
        Map<Long, Long> counts = new HashMap<>();
        jdbc.query("SELECT description FROM transactions WHERE owner_id = :owner", Map.of("owner", ownerId),
                rs -> {
                    categorizer.match(rs.getString(1)).ifPresent(rule ->
                            counts.merge(ruleIdByKeyword.get(rule.keyword()), 1L, Long::sum));
                });
        return counts;
    }

    @Transactional
    public CategoryDtos.RuleSaved createRule(Long ownerId, RuleRequest request) {
        Category category = get(ownerId, request.categoryId());
        String keyword = Categorizer.normalize(request.keyword());
        if (keyword.length() < 2) {
            throw new BadRequestException("The keyword needs at least 2 letters or digits");
        }
        CategoryRule rule = rules.findByOwnerIdAndKeyword(ownerId, keyword)
                .map(existing -> {
                    existing.setCategoryId(category.getId());
                    return existing;
                })
                .orElseGet(() -> rules.save(new CategoryRule(ownerId, category.getId(), keyword)));
        int updated = request.applyToExisting() ? applyRules(ownerId, true) : 0;
        log.info("Rule '{}' -> category {} for user {} ({} transactions updated)", keyword, category.getId(),
                ownerId, updated);
        RuleResponse response = listRules(ownerId).stream().filter(r -> r.id().equals(rule.getId()))
                .findFirst().orElseThrow();
        return new CategoryDtos.RuleSaved(response, updated);
    }

    @Transactional
    public void deleteRule(Long ownerId, Long id) {
        rules.delete(rules.findByIdAndOwnerId(id, ownerId)
                .orElseThrow(() -> new NotFoundException("Rule " + id + " not found")));
    }

    /**
     * Runs all rules over the user's transactions. With {@code onlyUncategorised} (the default) a
     * category the user picked by hand is never overwritten. The rule's category kind must match the
     * transaction type, so an income rule never lands on an expense.
     */
    @Transactional
    public int applyRules(Long ownerId, boolean onlyUncategorised) {
        Categorizer categorizer = categorizer(ownerId);
        Map<Long, TxnType> kinds = new HashMap<>();
        categories.findByOwnerIdOrderByKindAscNameAsc(ownerId).forEach(c -> kinds.put(c.getId(), c.getKind()));
        List<MapSqlParameterSource> updates = new ArrayList<>();
        jdbc.query("SELECT id, description, type, category_id FROM transactions WHERE owner_id = :owner"
                        + (onlyUncategorised ? " AND category_id IS NULL" : ""),
                Map.of("owner", ownerId), rs -> {
                    TxnType type = TxnType.valueOf(rs.getString("type"));
                    Long current = (Long) rs.getObject("category_id");
                    long id = rs.getLong("id");
                    categorizer.categorize(rs.getString("description"))
                            .filter(cat -> kinds.get(cat) == type)
                            .filter(cat -> !cat.equals(current))
                            .ifPresent(cat -> updates.add(new MapSqlParameterSource()
                                    .addValue("id", id).addValue("cat", cat)));
                });
        if (!updates.isEmpty()) {
            jdbc.batchUpdate("UPDATE transactions SET category_id = :cat, updated_at = now() WHERE id = :id",
                    updates.toArray(MapSqlParameterSource[]::new));
        }
        return updates.size();
    }
}
