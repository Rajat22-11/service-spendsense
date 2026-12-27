package com.spendsense.ledger.ingest;

/** The event cannot be stored, however often it is tried. The detail never holds a value from the event. */
class RejectedEventException extends RuntimeException {

    private final FailureReason reason;

    RejectedEventException(FailureReason reason, String detail) {
        super(detail);
        this.reason = reason;
    }

    static RejectedEventException invalid(String detail) {
        return new RejectedEventException(FailureReason.INVALID_EVENT, detail);
    }

    FailureReason reason() {
        return reason;
    }
}
