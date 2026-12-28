package com.spendsense.ledger.common;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;

/** Builds every error answer, so that all of them have the same fields. */
@Component
public class Problems {

    /** Request attributes. They outlive the logging context, which is gone when the container reports an error. */
    public static final String REQUEST_ID = Problems.class.getName() + ".requestId";
    public static final String CODE = Problems.class.getName() + ".code";

    private static final Logger log = LoggerFactory.getLogger(Problems.class);
    private static final String OWN_CODE = "com.spendsense.ledger.";
    private static final String RETRY_AFTER_SECONDS = "10";

    private final JsonMapper json;

    public Problems(JsonMapper json) {
        this.json = json;
    }

    static ProblemDetail of(HttpServletRequest request, ErrorCode code) {
        return of(request, code, code.status(), code.detail());
    }

    static ProblemDetail of(HttpServletRequest request, ErrorCode code, HttpStatusCode status, String detail) {
        request.setAttribute(CODE, code);
        Object failedUri = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setInstance(URI.create(failedUri == null ? request.getRequestURI() : failedUri.toString()));
        problem.setProperty("code", code);
        problem.setProperty("requestId", request.getAttribute(REQUEST_ID));
        return problem;
    }

    /** For errors found outside the controllers. */
    public void write(HttpServletRequest request, HttpServletResponse response, ErrorCode code) throws IOException {
        ProblemDetail problem = of(request, code);
        addRetryAfter(response, code);
        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getOutputStream().write(json.writeValueAsBytes(problem));
    }

    static void addRetryAfter(HttpServletResponse response, ErrorCode code) {
        if (code == ErrorCode.SERVICE_UNAVAILABLE) {
            response.setHeader(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
        }
    }

    /** Logs an error nobody expected and says how to answer it. Types and places only: messages can hold stored values. */
    public static ErrorCode report(Throwable error) {
        ErrorCode code = DatabaseErrors.isUnavailable(error)
                ? ErrorCode.SERVICE_UNAVAILABLE : ErrorCode.UNEXPECTED_ERROR;
        log.error("request failed code={} error={} cause={} at={}", code, error.getClass().getSimpleName(),
                NestedExceptionUtils.getMostSpecificCause(error).getClass().getSimpleName(), placeOf(error));
        return code;
    }

    /** The innermost line of our own code, or else the line that threw. */
    private static String placeOf(Throwable error) {
        String place = "unknown";
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            for (StackTraceElement line : cause.getStackTrace()) {
                // Proxies and lambdas carry our package name too, but have no line.
                if (line.getClassName().startsWith(OWN_CODE) && line.getLineNumber() > 0) {
                    return line.toString();
                }
            }
            if (cause.getStackTrace().length > 0) {
                place = cause.getStackTrace()[0].toString();
            }
        }
        return place;
    }
}
