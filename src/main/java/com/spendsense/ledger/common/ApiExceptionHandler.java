package com.spendsense.ledger.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.MismatchedInputException;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Every error as a ProblemDetail with a code, without SQL, stack traces or the values sent. */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    /** Names that Postgres gave to the unique constraints of V1. */
    private static final Map<String, ErrorCode> UNIQUE = Map.of(
            "friend_user_id_name_key", ErrorCode.NAME_TAKEN,
            "category_user_id_name_key", ErrorCode.NAME_TAKEN,
            "users_email_key", ErrorCode.EMAIL_TAKEN,
            "mailbox_mailbox_id_key", ErrorCode.MAILBOX_TAKEN);

    @ExceptionHandler
    ProblemDetail known(ApiException e, HttpServletRequest request) {
        ProblemDetail problem = Problems.of(request, e.code(), e.code().status(), e.getMessage());
        if (!e.errors().isEmpty()) {
            problem.setProperty("errors", e.errors());
        }
        return problem;
    }

    @ExceptionHandler
    ProblemDetail constraint(DataIntegrityViolationException e, HttpServletRequest request) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation && violation.getConstraintName() != null) {
                return Problems.of(request, UNIQUE.getOrDefault(violation.getConstraintName(), ErrorCode.CONFLICT));
            }
        }
        return Problems.of(request, ErrorCode.CONFLICT);
    }

    @ExceptionHandler
    ProblemDetail stale(OptimisticLockingFailureException e, HttpServletRequest request) {
        return Problems.of(request, ErrorCode.STALE_VERSION);
    }

    @ExceptionHandler
    ProblemDetail unexpected(Exception e, HttpServletRequest request, HttpServletResponse response) {
        ErrorCode code = Problems.report(e);
        Problems.addRetryAfter(response, code);
        return Problems.of(request, code);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> errors = new TreeMap<>();
        addFields(errors, "", e.getBindingResult().getFieldErrors());
        return invalid(e, ErrorCode.VALIDATION_FAILED, errors, headers, request);
    }

    /** Lists, whose elements are validated one by one. */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> errors = new TreeMap<>();
        for (ParameterValidationResult result : e.getParameterValidationResults()) {
            String element = result.getContainerIndex() == null ? "" : "[" + result.getContainerIndex() + "]";
            if (result instanceof ParameterErrors fields) {
                addFields(errors, element.isEmpty() ? "" : element + ".", fields.getFieldErrors());
            } else {
                String name = element.isEmpty() ? result.getMethodParameter().getParameterName() : element;
                result.getResolvableErrors().forEach(error -> errors.put(name, error.getDefaultMessage()));
            }
        }
        return invalid(e, ErrorCode.VALIDATION_FAILED, errors, headers, request);
    }

    /** Jackson's own message repeats the value, so only its path and the expected type are used. */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (e.getCause() instanceof MismatchedInputException mismatch && !mismatch.getPath().isEmpty()) {
            return invalid(e, ErrorCode.VALIDATION_FAILED,
                    Map.of(pathOf(mismatch.getPath()), expected(mismatch.getTargetType())), headers, request);
        }
        return invalid(e, ErrorCode.MALFORMED_BODY, Map.of(), headers, request);
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(
            TypeMismatchException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return invalid(e, ErrorCode.INVALID_PARAMETER,
                Map.of(String.valueOf(e.getPropertyName()), expected(e.getRequiredType())), headers, request);
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestParameter(
            MissingServletRequestParameterException e, HttpHeaders headers, HttpStatusCode status,
            WebRequest request) {
        return invalid(e, ErrorCode.INVALID_PARAMETER, Map.of(e.getParameterName(), "is required"), headers, request);
    }

    /** The way out for everything Spring MVC reports itself. Its own wording is replaced, as it can repeat values. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception e, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (body instanceof ProblemDetail ready && ready.getProperties() != null
                && ready.getProperties().containsKey("code")) {
            return super.handleExceptionInternal(e, body, headers, status, request);
        }
        ErrorCode code = status.is5xxServerError() ? Problems.report(e) : ErrorCode.of(status);
        HttpStatusCode answered = status.is5xxServerError() ? code.status() : status;
        return super.handleExceptionInternal(e, Problems.of(servlet(request), code, answered, code.detail()),
                headers, answered, request);
    }

    private ResponseEntity<Object> invalid(Exception e, ErrorCode code, Map<String, String> errors,
                                           HttpHeaders headers, WebRequest request) {
        ProblemDetail problem = Problems.of(servlet(request), code);
        if (!errors.isEmpty()) {
            problem.setProperty("errors", errors);
        }
        return handleExceptionInternal(e, problem, headers, code.status(), request);
    }

    private static void addFields(Map<String, String> errors, String prefix, List<FieldError> fields) {
        fields.forEach(field -> errors.put(prefix + field.getField(), field.getDefaultMessage()));
    }

    private static String pathOf(List<JacksonException.Reference> path) {
        StringBuilder name = new StringBuilder();
        for (JacksonException.Reference step : path) {
            if (step.getPropertyName() == null) {
                name.append('[').append(step.getIndex()).append(']');
            } else {
                name.append(name.isEmpty() ? "" : ".").append(step.getPropertyName());
            }
        }
        return name.toString();
    }

    private static String expected(Class<?> type) {
        if (type == null) {
            return "has the wrong type";
        }
        if (type.isEnum()) {
            return Arrays.stream(type.getEnumConstants()).map(Object::toString)
                    .collect(Collectors.joining(", ", "must be one of ", ""));
        }
        if (Number.class.isAssignableFrom(type)) {
            return "must be a number";
        }
        if (type == Boolean.class) {
            return "must be true or false";
        }
        if (type == LocalDate.class) {
            return "must be a date such as 2026-12-31";
        }
        if (type == YearMonth.class) {
            return "must be a month such as 2026-12";
        }
        return "has the wrong type";
    }

    private static HttpServletRequest servlet(WebRequest request) {
        return ((ServletWebRequest) request).getRequest();
    }
}
