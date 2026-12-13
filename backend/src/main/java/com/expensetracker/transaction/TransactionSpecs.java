package com.expensetracker.transaction;

import jakarta.persistence.criteria.Predicate;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.data.jpa.domain.Specification;

/** Builds the list/export filter as one JPA criteria query. */
public final class TransactionSpecs {

    private TransactionSpecs() {
    }

    public record Filter(LocalDate from, LocalDate to, Long categoryId, Boolean uncategorized, TxnType type, String q,
            Long importBatchId) {
    }

    public static Specification<Transaction> of(Long ownerId, Filter f) {
        return (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("ownerId"), ownerId));
            if (f.from() != null) {
                p.add(cb.greaterThanOrEqualTo(root.get("date"), f.from()));
            }
            if (f.to() != null) {
                p.add(cb.lessThanOrEqualTo(root.get("date"), f.to()));
            }
            if (Boolean.TRUE.equals(f.uncategorized())) {
                p.add(cb.isNull(root.get("categoryId")));
            } else if (f.categoryId() != null) {
                p.add(cb.equal(root.get("categoryId"), f.categoryId()));
            }
            if (f.type() != null) {
                p.add(cb.equal(root.get("type"), f.type()));
            }
            if (f.importBatchId() != null) {
                p.add(cb.equal(root.get("importBatchId"), f.importBatchId()));
            }
            if (f.q() != null && !f.q().isBlank()) {
                String like = "%" + f.q().trim().toLowerCase(Locale.ROOT)
                        .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("description")), like, '\\'),
                        cb.like(cb.lower(cb.coalesce(root.get("notes"), "")), like, '\\')));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
    }
}
