package com.spendsense.ledger.config;

import com.spendsense.ledger.common.ErrorCode;
import com.spendsense.ledger.common.Problems;
import com.spendsense.ledger.user.CurrentUser;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.event.Level;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatusCode;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Gives each request an id and logs one line for it. Runs before the security filters, so that a failed login is
 * covered too. Logs the route pattern only: a path or query string can hold anything.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLogFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Request-Id";

    private static final Logger log = LoggerFactory.getLogger(RequestLogFilter.class);
    private static final String MDC_KEY = "requestId";
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9-]{8,64}");

    private final RequestAttributeSecurityContextRepository logins = new RequestAttributeSecurityContextRepository();
    private final Problems problems;

    public RequestLogFilter(Problems problems) {
        this.problems = problems;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        String sent = request.getHeader(HEADER);
        String id = sent != null && SAFE_ID.matcher(sent).matches() ? sent : UUID.randomUUID().toString();
        request.setAttribute(Problems.REQUEST_ID, id);
        response.setHeader(HEADER, id);
        MDC.put(MDC_KEY, id);
        try {
            chain.doFilter(request, response);
        } catch (Exception e) {
            // The container would log the message of the exception, which can hold stored values.
            ErrorCode code = Problems.report(e);
            if (response.isCommitted()) {
                throw new ServletException("The response could not be completed");
            }
            problems.write(request, response, code);
        } finally {
            logRequest(request, response, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            MDC.remove(MDC_KEY);
        }
    }

    private void logRequest(HttpServletRequest request, HttpServletResponse response, long millis) {
        String route = routeOf(request);
        Object code = request.getAttribute(Problems.CODE);
        // The firewall only sets a status here. The answer is written later, by the error controller.
        if (code == null && response.getStatus() >= 400) {
            code = ErrorCode.of(HttpStatusCode.valueOf(response.getStatus()));
        }
        Level level = Level.INFO;
        if (route.startsWith("/actuator/")) {
            level = Level.DEBUG;
        } else if (response.getStatus() >= 500) {
            level = Level.ERROR;
        }
        log.atLevel(level).log("request method={} route={} status={} code={} ms={} userId={}", request.getMethod(),
                route, response.getStatus(), code == null ? "-" : code, millis, userIdOf(request));
    }

    /** "none" when nothing matched, or when the request was refused before a route was looked for. */
    private static String routeOf(HttpServletRequest request) {
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        return pattern == null || pattern.equals("/**") ? "none" : pattern.toString();
    }

    private Object userIdOf(HttpServletRequest request) {
        Authentication login = logins.loadDeferredContext(request).get().getAuthentication();
        return login != null && login.getPrincipal() instanceof CurrentUser user ? user.id() : "-";
    }
}
