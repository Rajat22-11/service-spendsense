package com.spendsense.ledger.transaction;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface TransactionRepository extends JpaRepository<Transaction, Long>,
        JpaSpecificationExecutor<Transaction> {

    Optional<Transaction> findByIdAndUserId(Long id, Long userId);

    /** Holds the row until the end of the transaction, so that sums over its splits and settlements stay true. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Transaction t where t.id = :id and t.userId = :userId")
    Optional<Transaction> lockByIdAndUserId(Long id, Long userId);

    List<Transaction> findByUserIdAndSource(Long userId, Source source);

    boolean existsByUserIdAndDedupeKey(Long userId, String dedupeKey);

    Optional<Transaction> findFirstByUserIdAndStatusAndCounterpartyVpaOrderByTxnDateDescIdDesc(
            Long userId, Status status, String counterpartyVpa);

    Optional<Transaction> findFirstByUserIdAndStatusAndCounterpartyNameOrderByTxnDateDescIdDesc(
            Long userId, Status status, String counterpartyName);
}
