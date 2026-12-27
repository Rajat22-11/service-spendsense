package com.spendsense.ledger.friend;

import java.math.BigDecimal;
import java.time.LocalDate;

public record SettlementResponse(Long id, Long friendId, Long txnId, BigDecimal amount, LocalDate settledOn,
                                 String note) {

    static SettlementResponse from(Settlement settlement) {
        return new SettlementResponse(settlement.getId(), settlement.getFriendId(), settlement.getTxnId(),
                settlement.getAmount(), settlement.getSettledOn(), settlement.getNote());
    }
}
