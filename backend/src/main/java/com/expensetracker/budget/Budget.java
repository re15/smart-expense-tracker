package com.expensetracker.budget;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A monthly spending limit in the owner's base currency; repeats every month. */
@Entity
@Table(name = "budgets")
@Getter
@Setter
@NoArgsConstructor
public class Budget {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    /** null = overall budget across all expense categories. */
    @Column(name = "category_id")
    private Long categoryId;

    @Column(name = "monthly_limit", nullable = false, precision = 14, scale = 2)
    private BigDecimal monthlyLimit;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public Budget(Long ownerId, Long categoryId, BigDecimal monthlyLimit) {
        this.ownerId = ownerId;
        this.categoryId = categoryId;
        this.monthlyLimit = monthlyLimit;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }
}
