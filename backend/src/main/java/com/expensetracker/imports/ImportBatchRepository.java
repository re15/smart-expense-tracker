package com.expensetracker.imports;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ImportBatchRepository extends JpaRepository<ImportBatch, Long> {

    List<ImportBatch> findTop20ByOwnerIdOrderByCreatedAtDesc(Long ownerId);

    Optional<ImportBatch> findByIdAndOwnerId(Long id, Long ownerId);
}
