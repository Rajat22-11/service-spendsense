package com.spendsense.ledger.friend;

import com.spendsense.ledger.common.Money;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.List;

public interface SplitRepository extends JpaRepository<Split, Long> {

    @Query("""
            select new com.spendsense.ledger.friend.SplitResponse(f.id, f.name, s.amount)
            from Split s join Friend f on f.id = s.friendId and f.userId = s.userId
            where s.userId = :userId and s.txnId = :txnId order by f.name""")
    List<SplitResponse> sharesOf(Long userId, Long txnId);

    default BigDecimal sumOf(Long userId, Long txnId) {
        return Money.sum(sharesOf(userId, txnId).stream().map(SplitResponse::amount));
    }

    /** Runs at once, so that the new shares do not meet the old ones in the unique constraint. */
    @Modifying
    @Query("delete from Split s where s.userId = :userId and s.txnId = :txnId")
    void deleteSharesOf(Long userId, Long txnId);
}
