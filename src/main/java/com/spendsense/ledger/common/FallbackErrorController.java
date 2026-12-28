package com.spendsense.ledger.common;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

import java.io.IOException;

/** Answers errors that the container reports, such as a URL the firewall refuses. */
@Controller
public class FallbackErrorController implements ErrorController {

    private final Problems problems;

    public FallbackErrorController(Problems problems) {
        this.problems = problems;
    }

    @RequestMapping("/error")
    void error(HttpServletRequest request, HttpServletResponse response) throws IOException {
        // Without a status somebody has called /error like any other path.
        Object status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        problems.write(request, response,
                status == null ? ErrorCode.NOT_FOUND : ErrorCode.of(HttpStatusCode.valueOf((Integer) status)));
    }
}
