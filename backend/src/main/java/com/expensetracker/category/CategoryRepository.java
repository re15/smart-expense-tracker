package com.expensetracker.category;

import com.expensetracker.transaction.TxnType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRepository extends JpaRepository<Category, Long> {

    List<Category> findByOwnerIdOrderByKindAscNameAsc(Long ownerId);

    Optional<Category> findByIdAndOwnerId(Long id, Long ownerId);

    boolean existsByOwnerIdAndKindAndNameIgnoreCase(Long ownerId, TxnType kind, String name);

    Optional<Category> findByOwnerIdAndKindAndNameIgnoreCase(Long ownerId, TxnType kind, String name);
}
