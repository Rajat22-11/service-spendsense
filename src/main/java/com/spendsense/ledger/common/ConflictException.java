package com.spendsense.ledger.common;

/** The request is well formed but conflicts with stored data. The message is sent to the caller. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
