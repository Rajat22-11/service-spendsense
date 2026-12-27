package com.spendsense.ledger.common;

/** Also thrown for another user's data, so that both cases look the same to the caller. */
public class NotFoundException extends RuntimeException {

    public NotFoundException() {
        super("Not found");
    }
}
