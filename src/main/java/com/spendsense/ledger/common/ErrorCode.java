package com.spendsense.ledger.common;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/** Why a request failed. The names are part of the API: a UI decides by them. The sentences may change. */
public enum ErrorCode {

    BAD_REQUEST(HttpStatus.BAD_REQUEST, "The request is not valid"),
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Some fields are not valid"),
    INVALID_PARAMETER(HttpStatus.BAD_REQUEST, "A parameter is missing or not valid"),
    MALFORMED_BODY(HttpStatus.BAD_REQUEST, "The body is missing or cannot be read as JSON"),
    KIND_DIRECTION_MISMATCH(HttpStatus.BAD_REQUEST, "The kind does not fit the direction"),
    INVALID_STATUS(HttpStatus.BAD_REQUEST, "Status can be REVIEWED or IGNORED"),
    DUPLICATE_SHARE(HttpStatus.BAD_REQUEST, "Each friend can have one share"),
    WRONG_CURRENT_PASSWORD(HttpStatus.BAD_REQUEST, "Current password is wrong"),
    INVALID_PASSWORD(HttpStatus.BAD_REQUEST, "Password must have 1 to 72 bytes"),

    LOGIN_REQUIRED(HttpStatus.UNAUTHORIZED, "Login is required"),
    LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "Email or password is wrong"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "Not allowed"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "Not found"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "This method is not supported here"),
    NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE, "Only JSON can be returned"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "The body must be sent as application/json"),

    STALE_VERSION(HttpStatus.CONFLICT, "Changed since it was loaded; load it again"),
    NAME_TAKEN(HttpStatus.CONFLICT, "This name is already in use"),
    EMAIL_TAKEN(HttpStatus.CONFLICT, "Email is already in use"),
    MAILBOX_TAKEN(HttpStatus.CONFLICT, "Mailbox is already mapped"),
    BANK_FACT_READ_ONLY(HttpStatus.CONFLICT, "Only category, note, kind and status of a bank row can be changed"),
    BANK_ROW_NOT_DELETABLE(HttpStatus.CONFLICT, "A bank row cannot be deleted; ignore it instead"),
    ROW_IS_SPLIT(HttpStatus.CONFLICT, "The row is split with friends; change the split first"),
    ROW_HAS_REPAYMENTS(HttpStatus.CONFLICT, "The row is linked to repayments; remove them first"),
    NOT_AN_EXPENSE(HttpStatus.CONFLICT, "Only an expense can be split"),
    SHARES_EXCEED_AMOUNT(HttpStatus.CONFLICT, "The shares are more than the amount"),
    NOT_A_CREDIT(HttpStatus.CONFLICT, "A repayment can only be linked to a credit"),
    REPAYMENT_EXISTS(HttpStatus.CONFLICT, "This friend is already linked to the row"),
    REPAYMENTS_EXCEED_AMOUNT(HttpStatus.CONFLICT, "The linked repayments are more than the amount"),
    EVENT_STILL_REJECTED(HttpStatus.CONFLICT, "Still not stored"),
    CONFLICT(HttpStatus.CONFLICT, "Conflicts with stored data"),

    UNEXPECTED_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error"),
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "The service is not available right now; try again shortly");

    private final HttpStatus status;
    private final String detail;

    ErrorCode(HttpStatus status, String detail) {
        this.status = status;
        this.detail = detail;
    }

    public HttpStatus status() {
        return status;
    }

    public String detail() {
        return detail;
    }

    /** For errors that the framework reports by status only. */
    public static ErrorCode of(HttpStatusCode status) {
        return switch (status.value()) {
            case 401 -> LOGIN_REQUIRED;
            case 403 -> FORBIDDEN;
            case 404 -> NOT_FOUND;
            case 405 -> METHOD_NOT_ALLOWED;
            case 406 -> NOT_ACCEPTABLE;
            case 409 -> CONFLICT;
            case 415 -> UNSUPPORTED_MEDIA_TYPE;
            case 503 -> SERVICE_UNAVAILABLE;
            default -> status.is4xxClientError() ? BAD_REQUEST : UNEXPECTED_ERROR;
        };
    }
}
