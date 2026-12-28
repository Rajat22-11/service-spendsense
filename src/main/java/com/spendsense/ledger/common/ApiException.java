package com.spendsense.ledger.common;

import java.util.Map;

/**
 * A request that cannot be carried out for a known reason. The message is sent to the caller.
 * Another user's data gives {@link ErrorCode#NOT_FOUND}, the same as data that does not exist.
 */
public class ApiException extends RuntimeException {

    private final ErrorCode code;
    /** Field name to what is wrong with it, as in the answers to a failed validation. */
    private final Map<String, String> errors;

    public ApiException(ErrorCode code) {
        this(code, code.detail());
    }

    public ApiException(ErrorCode code, String detail) {
        this(code, detail, Map.of());
    }

    private ApiException(ErrorCode code, String detail, Map<String, String> errors) {
        super(detail);
        this.code = code;
        this.errors = errors;
    }

    /** A rule about one field that annotations cannot express. */
    public static ApiException invalid(String field, String message) {
        return invalid(ErrorCode.VALIDATION_FAILED, field, message);
    }

    public static ApiException invalid(ErrorCode code, String field, String message) {
        return new ApiException(code, code.detail(), Map.of(field, message));
    }

    public Map<String, String> errors() {
        return errors;
    }

    public static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND);
    }

    public ErrorCode code() {
        return code;
    }
}
