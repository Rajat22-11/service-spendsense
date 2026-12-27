package com.spendsense.ledger.friend;

import java.math.BigDecimal;

/** A negative balance means that the user owes the friend. */
public record FriendResponse(Long id, String name, boolean active, BigDecimal balance) {
}
