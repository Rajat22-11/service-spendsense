package com.spendsense.ledger.statement;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CardStatementRepository extends JpaRepository<CardStatement, Long> {

    boolean existsByUserIdAndDedupeKey(Long userId, String dedupeKey);

    Page<CardStatement> findByUserIdOrderByPeriodDescIdDesc(Long userId, Pageable page);
}
