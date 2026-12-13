package com.expensetracker.transaction;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TransactionRepository extends JpaRepository<Transaction, Long>, JpaSpecificationExecutor<Transaction> {

    Optional<Transaction> findByIdAndOwnerId(Long id, Long ownerId);

    List<Transaction> findByOwnerIdAndIdIn(Long ownerId, Collection<Long> ids);

    List<Transaction> findByOwnerId(Long ownerId);

    @Query("SELECT t.fingerprint, count(t) FROM Transaction t WHERE t.ownerId = :owner AND t.fingerprint IN :fps "
            + "GROUP BY t.fingerprint")
    List<Object[]> countByFingerprints(@Param("owner") Long ownerId, @Param("fps") Collection<String> fingerprints);

    @Modifying
    @Query("UPDATE Transaction t SET t.duplicateDismissed = true WHERE t.ownerId = :owner AND t.id IN :ids")
    int dismissDuplicates(@Param("owner") Long ownerId, @Param("ids") Collection<Long> ids);
}
