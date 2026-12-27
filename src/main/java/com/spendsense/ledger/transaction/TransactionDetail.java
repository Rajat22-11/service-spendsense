package com.spendsense.ledger.transaction;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.spendsense.ledger.friend.SplitResponse;

import java.math.BigDecimal;
import java.util.List;

public record TransactionDetail(@JsonUnwrapped TransactionResponse transaction, List<SplitResponse> splits,
                                BigDecimal myShare) {
}
