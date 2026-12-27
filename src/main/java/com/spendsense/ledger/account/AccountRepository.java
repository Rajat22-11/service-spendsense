package com.spendsense.ledger.account;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {

    Optional<Account> findByIdAndUserId(Long id, Long userId);

    boolean existsByIdAndUserId(Long id, Long userId);

    Optional<Account> findByUserIdAndBankAndInstrumentAndLast4(Long userId, String bank, Instrument instrument,
                                                               String last4);

    List<Account> findByUserIdAndInstrument(Long userId, Instrument instrument);

    Page<Account> findByUserIdOrderByIdDesc(Long userId, Pageable page);
}
