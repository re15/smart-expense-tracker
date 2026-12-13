package com.expensetracker.budget;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface BudgetRepository extends JpaRepository<Budget, Long> {

    List<Budget> findByOwnerId(Long ownerId);

    Optional<Budget> findByIdAndOwnerId(Long id, Long ownerId);

    boolean existsByOwnerIdAndCategoryId(Long ownerId, Long categoryId);

    boolean existsByOwnerIdAndCategoryIdIsNull(Long ownerId);

    @Query("SELECT DISTINCT b.ownerId FROM Budget b")
    List<Long> findOwnersWithBudgets();
}
