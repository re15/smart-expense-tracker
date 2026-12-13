package com.expensetracker.category;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRuleRepository extends JpaRepository<CategoryRule, Long> {

    List<CategoryRule> findByOwnerIdOrderByKeywordAsc(Long ownerId);

    Optional<CategoryRule> findByIdAndOwnerId(Long id, Long ownerId);

    Optional<CategoryRule> findByOwnerIdAndKeyword(Long ownerId, String keyword);
}
