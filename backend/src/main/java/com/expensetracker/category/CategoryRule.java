package com.expensetracker.category;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "category_rules")
@Getter
@Setter
@NoArgsConstructor
public class CategoryRule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;

    /** Stored normalised (see {@link Categorizer#normalize}). */
    @Column(nullable = false)
    private String keyword;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public CategoryRule(Long ownerId, Long categoryId, String keyword) {
        this.ownerId = ownerId;
        this.categoryId = categoryId;
        this.keyword = keyword;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }
}
