package com.expensetracker.transaction;

import com.expensetracker.auth.AuthService;
import com.expensetracker.auth.User;
import com.expensetracker.category.Categorizer;
import com.expensetracker.category.Category;
import com.expensetracker.category.CategoryDtos;
import com.expensetracker.category.CategoryRepository;
import com.expensetracker.category.CategoryService;
import com.expensetracker.common.BadRequestException;
import com.expensetracker.common.NotFoundException;
import com.expensetracker.fx.FxService;
import com.expensetracker.transaction.TransactionDtos.BulkRequest;
import com.expensetracker.transaction.TransactionDtos.CategoryChange;
import com.expensetracker.transaction.TransactionDtos.CategoryChangeResult;
import com.expensetracker.transaction.TransactionDtos.DuplicateGroup;
import com.expensetracker.transaction.TransactionDtos.PageResponse;
import com.expensetracker.transaction.TransactionDtos.TransactionRequest;
import com.expensetracker.transaction.TransactionDtos.TransactionResponse;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionService {

    static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("date"), Sort.Order.desc("id"));

    private final TransactionRepository transactions;
    private final CategoryRepository categories;
    private final CategoryService categoryService;
    private final AuthService authService;
    private final FxService fx;
    private final NamedParameterJdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    private final jakarta.persistence.EntityManager entityManager;

    public TransactionService(TransactionRepository transactions, CategoryRepository categories,
            CategoryService categoryService, AuthService authService, FxService fx, NamedParameterJdbcTemplate jdbc,
            ApplicationEventPublisher events, jakarta.persistence.EntityManager entityManager) {
        this.transactions = transactions;
        this.categories = categories;
        this.categoryService = categoryService;
        this.authService = authService;
        this.fx = fx;
        this.jdbc = jdbc;
        this.events = events;
        this.entityManager = entityManager;
    }

    @Transactional(readOnly = true)
    public PageResponse<TransactionResponse> list(Long ownerId, TransactionSpecs.Filter filter, int page, int size) {
        var spec = TransactionSpecs.of(ownerId, filter);
        Page<Transaction> result = transactions.findAll(spec, PageRequest.of(page, size, NEWEST_FIRST));
        Mapper mapper = mapper(ownerId);
        // Totals across the whole filtered set (not just this page): one SUM ... GROUP BY type query.
        Map<TxnType, BigDecimal> totals = new HashMap<>();
        var cb = entityManager.getCriteriaBuilder();
        var query = cb.createQuery(Object[].class);
        var root = query.from(Transaction.class);
        query.multiselect(root.get("type"), cb.sum(root.<BigDecimal>get("amountBase")))
                .where(spec.toPredicate(root, query, cb))
                .groupBy(root.get("type"));
        for (Object[] row : entityManager.createQuery(query).getResultList()) {
            totals.put((TxnType) row[0], (BigDecimal) row[1]);
        }
        BigDecimal income = totals.getOrDefault(TxnType.INCOME, BigDecimal.ZERO);
        BigDecimal expense = totals.getOrDefault(TxnType.EXPENSE, BigDecimal.ZERO);
        return new PageResponse<>(result.getContent().stream().map(mapper::map).toList(), result.getNumber(),
                result.getSize(), result.getTotalElements(), result.getTotalPages(), income, expense);
    }

    @Transactional(readOnly = true)
    public List<Transaction> findAll(Long ownerId, TransactionSpecs.Filter filter) {
        return transactions.findAll(TransactionSpecs.of(ownerId, filter), NEWEST_FIRST);
    }

    @Transactional(readOnly = true)
    public TransactionResponse get(Long ownerId, Long id) {
        return mapper(ownerId).map(find(ownerId, id));
    }

    @Transactional
    public TransactionResponse create(Long ownerId, TransactionRequest request) {
        Transaction t = new Transaction();
        t.setOwnerId(ownerId);
        apply(ownerId, t, request);
        transactions.save(t);
        events.publishEvent(new TransactionsChangedEvent(ownerId));
        return mapper(ownerId).map(t);
    }

    @Transactional
    public TransactionResponse update(Long ownerId, Long id, TransactionRequest request) {
        Transaction t = find(ownerId, id);
        apply(ownerId, t, request);
        events.publishEvent(new TransactionsChangedEvent(ownerId));
        return mapper(ownerId).map(t);
    }

    private void apply(Long ownerId, Transaction t, TransactionRequest request) {
        User user = authService.get(ownerId);
        String currency = request.currency() == null || request.currency().isBlank()
                ? user.getBaseCurrency() : fx.requireSupported(request.currency());
        t.setDate(request.date());
        t.setDescription(request.description().trim());
        t.setType(request.type());
        t.setAmount(request.amount().setScale(2, RoundingMode.HALF_EVEN));
        t.setCurrency(currency);
        BigDecimal rate = fx.rate(currency, user.getBaseCurrency(), request.date());
        t.setFxRate(rate);
        t.setAmountBase(FxService.convert(t.getAmount(), rate));
        t.setNotes(request.notes() == null || request.notes().isBlank() ? null : request.notes().trim());
        if (request.categoryId() != null) {
            t.setCategoryId(checkedCategory(ownerId, request.categoryId(), request.type()).getId());
        } else {
            Map<Long, Category> owned = categoryMap(ownerId);
            t.setCategoryId(categoryService.categorizer(ownerId).categorize(t.getDescription())
                    .filter(c -> owned.get(c).getKind() == request.type())
                    .orElse(null));
        }
        t.refreshFingerprint();
    }

    @Transactional
    public void delete(Long ownerId, Long id) {
        transactions.delete(find(ownerId, id));
        events.publishEvent(new TransactionsChangedEvent(ownerId));
    }

    /** Sets a category by hand, optionally "remembering" it as a rule for this merchant. */
    @Transactional
    public CategoryChangeResult changeCategory(Long ownerId, Long id, CategoryChange change) {
        Transaction t = find(ownerId, id);
        if (change.categoryId() == null) {
            t.setCategoryId(null);
            events.publishEvent(new TransactionsChangedEvent(ownerId));
            return new CategoryChangeResult(mapper(ownerId).map(t), null, 0);
        }
        Category category = checkedCategory(ownerId, change.categoryId(), t.getType());
        t.setCategoryId(category.getId());
        CategoryDtos.RuleResponse rule = null;
        int others = 0;
        if (change.remember()) {
            String keyword = Categorizer.suggestKeyword(t.getDescription());
            if (keyword.isBlank()) {
                throw new BadRequestException("Couldn't find a merchant name in \"" + t.getDescription()
                        + "\". Add a rule by hand on the Rules page instead.");
            }
            transactions.flush();
            CategoryDtos.RuleSaved saved = categoryService.createRule(ownerId,
                    new CategoryDtos.RuleRequest(keyword, category.getId(), true));
            rule = saved.rule();
            others = saved.transactionsUpdated();
        }
        events.publishEvent(new TransactionsChangedEvent(ownerId));
        return new CategoryChangeResult(mapper(ownerId).map(t), rule, others);
    }

    @Transactional
    public int bulk(Long ownerId, BulkRequest request) {
        List<Transaction> selected = transactions.findByOwnerIdAndIdIn(ownerId, request.ids());
        if (selected.size() != request.ids().stream().distinct().count()) {
            throw new NotFoundException("Some of the selected transactions no longer exist");
        }
        switch (request.action()) {
            case DELETE -> transactions.deleteAll(selected);
            case CATEGORIZE -> {
                if (request.categoryId() == null) {
                    selected.forEach(t -> t.setCategoryId(null));
                } else {
                    Category category = categoryService.get(ownerId, request.categoryId());
                    if (selected.stream().anyMatch(t -> t.getType() != category.getKind())) {
                        throw new BadRequestException("\"" + category.getName() + "\" is an " + category.getKind()
                                .name().toLowerCase() + " category, but the selection includes other transaction types");
                    }
                    selected.forEach(t -> t.setCategoryId(category.getId()));
                }
            }
        }
        events.publishEvent(new TransactionsChangedEvent(ownerId));
        return selected.size();
    }

    /**
     * Likely duplicates: same type, amount and currency within 3 days, and the same description or the
     * same merchant. Pairs are grouped (A~B and B~C give one group A, B, C). Groups the user marked
     * "not duplicates" are hidden.
     */
    @Transactional(readOnly = true)
    public List<DuplicateGroup> findDuplicates(Long ownerId) {
        List<long[]> pairs = new ArrayList<>();
        Map<Long, String> reasons = new HashMap<>();
        jdbc.query("""
                SELECT a.id AS a_id, b.id AS b_id, a.description AS a_desc, b.description AS b_desc,
                       a.fingerprint = b.fingerprint AS exact
                FROM transactions a
                JOIN transactions b ON b.owner_id = a.owner_id AND b.id > a.id
                     AND b.type = a.type AND b.amount = a.amount AND b.currency = a.currency
                     AND abs(b.txn_date - a.txn_date) <= 3
                WHERE a.owner_id = :owner AND NOT (a.duplicate_dismissed AND b.duplicate_dismissed)
                """, Map.of("owner", ownerId), rs -> {
            boolean exact = rs.getBoolean("exact");
            String merchantA = Categorizer.suggestKeyword(rs.getString("a_desc"));
            String merchantB = Categorizer.suggestKeyword(rs.getString("b_desc"));
            boolean sameMerchant = !merchantA.isBlank() && merchantA.equals(merchantB);
            if (exact || sameMerchant) {
                long a = rs.getLong("a_id");
                pairs.add(new long[] {a, rs.getLong("b_id")});
                reasons.merge(a, exact ? "Same date, amount and description"
                        : "Same amount and merchant within 3 days", (x, y) -> x.startsWith("Same date") ? x : y);
            }
        });
        if (pairs.isEmpty()) {
            return List.of();
        }
        Map<Long, Long> parent = new HashMap<>();
        for (long[] p : pairs) {
            union(parent, p[0], p[1]);
        }
        Map<Long, List<Long>> groups = new LinkedHashMap<>();
        parent.keySet().forEach(id -> groups.computeIfAbsent(root(parent, id), k -> new ArrayList<>()).add(id));
        Mapper mapper = mapper(ownerId);
        Map<Long, Transaction> byId = new HashMap<>();
        transactions.findByOwnerIdAndIdIn(ownerId, parent.keySet()).forEach(t -> byId.put(t.getId(), t));
        return groups.values().stream()
                .map(ids -> {
                    List<TransactionResponse> members = ids.stream().sorted().map(byId::get)
                            .filter(Objects::nonNull).map(mapper::map).toList();
                    String reason = ids.stream().map(reasons::get).filter(Objects::nonNull)
                            .filter(r -> r.startsWith("Same date")).findFirst()
                            .orElse("Same amount and merchant within 3 days");
                    return new DuplicateGroup(reason, members);
                })
                .sorted((x, y) -> y.transactions().get(0).date().compareTo(x.transactions().get(0).date()))
                .toList();
    }

    @Transactional
    public int dismissDuplicates(Long ownerId, List<Long> ids) {
        return transactions.dismissDuplicates(ownerId, ids);
    }

    private static void union(Map<Long, Long> parent, long a, long b) {
        parent.putIfAbsent(a, a);
        parent.putIfAbsent(b, b);
        long ra = root(parent, a);
        long rb = root(parent, b);
        if (ra != rb) {
            parent.put(Math.max(ra, rb), Math.min(ra, rb));
        }
    }

    private static long root(Map<Long, Long> parent, long id) {
        long r = id;
        while (parent.get(r) != r) {
            r = parent.get(r);
        }
        return r;
    }

    // ---- helpers ----

    Transaction find(Long ownerId, Long id) {
        return transactions.findByIdAndOwnerId(id, ownerId)
                .orElseThrow(() -> new NotFoundException("Transaction " + id + " not found"));
    }

    private Category checkedCategory(Long ownerId, Long categoryId, TxnType type) {
        Category category = categoryService.get(ownerId, categoryId);
        if (category.getKind() != type) {
            throw new BadRequestException("\"" + category.getName() + "\" is an "
                    + category.getKind().name().toLowerCase() + " category and can't be used for "
                    + type.name().toLowerCase() + " transactions");
        }
        return category;
    }

    private Map<Long, Category> categoryMap(Long ownerId) {
        Map<Long, Category> map = new HashMap<>();
        categories.findByOwnerIdOrderByKindAscNameAsc(ownerId).forEach(c -> map.put(c.getId(), c));
        return map;
    }

    public Mapper mapper(Long ownerId) {
        return new Mapper(categoryMap(ownerId));
    }

    /** Maps entities to responses with one category lookup per request instead of one per row. */
    public static final class Mapper {
        private final Map<Long, Category> categories;

        Mapper(Map<Long, Category> categories) {
            this.categories = categories;
        }

        public TransactionResponse map(Transaction t) {
            Category c = t.getCategoryId() == null ? null : categories.get(t.getCategoryId());
            return new TransactionResponse(t.getId(), t.getDate(), t.getDescription(), t.getType(), t.getAmount(),
                    t.getCurrency(), t.getFxRate(), t.getAmountBase(), t.getCategoryId(),
                    c == null ? null : c.getName(), c == null ? null : c.getIcon(), t.getNotes(),
                    t.getImportBatchId(), Categorizer.suggestKeyword(t.getDescription()), t.getCreatedAt());
        }

        public String categoryName(Long id) {
            Category c = id == null ? null : categories.get(id);
            return c == null ? "" : c.getName();
        }
    }
}
