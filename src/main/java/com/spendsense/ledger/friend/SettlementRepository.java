package com.spendsense.ledger.friend;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SettlementRepository extends JpaRepository<Settlement, Long> {

    Optional<Settlement> findByIdAndUserId(Long id, Long userId);

    List<Settlement> findByUserIdAndTxnId(Long userId, Long txnId);
}
