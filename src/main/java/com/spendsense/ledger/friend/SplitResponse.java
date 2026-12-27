package com.spendsense.ledger.friend;

import java.math.BigDecimal;

public record SplitResponse(Long friendId, String friendName, BigDecimal amount) {
}
