package com.spendsense.ledger.config;

import com.spendsense.ledger.IntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

@ExtendWith(OutputCaptureExtension.class)
class RequestLogTest extends IntegrationTest {

    @Autowired
    private RequestLogFilter filter;

    /** What the tests send or store and no line may repeat. "private" marks names, notes and the like. */
    @AfterEach
    void logsHoldNoPrivateData(CapturedOutput output) {
        assertThat(output.getAll()).doesNotContainIgnoringCase("private", "@example", "bcrypt", PASSWORD,
                "Authorization", "Basic ");
        assertThat(MDC.get("requestId")).isNull();
    }

    @Test
    void theIdOfTheCallerIsUsedEverywhere(CapturedOutput output) throws Exception {
        MockHttpServletResponse response = send("ui-request-0001", "/api/transactions/999");
        assertThat(response.getHeader("X-Request-Id")).isEqualTo("ui-request-0001");
        assertThat(json.readTree(response.getContentAsString()).get("requestId").asString())
                .isEqualTo("ui-request-0001");
        assertThat(requests(output)).singleElement().asString().contains("[ui-request-0001]");
    }

    @Test
    void aMissingOrUnsafeIdIsReplaced(CapturedOutput output) throws Exception {
        for (String unsafe : new String[]{null, "short", "x".repeat(65), "unsafe-id\nforged line", "unsafe id 12"}) {
            assertThat(send(unsafe, "/api/me").getHeader("X-Request-Id")).as(unsafe).matches("[0-9a-f-]{36}");
        }
        assertThat(output.getAll()).doesNotContain("unsafe", "forged", "x".repeat(65));
    }

    @Test
    void logsTheRouteAndNeverThePathOrQuery(CapturedOutput output) {
        TestUser asha = user("asha");
        long id = post(asha, "/api/transactions", "{\"kind\": \"EXPENSE\", \"direction\": \"DEBIT\", "
                + "\"amount\": \"5\", \"txnDate\": \"2026-12-05\", \"note\": \"private note\"}").id();
        patch(asha, "/api/transactions/" + id, "{\"version\": 9, \"note\": \"private note\"}");
        get(asha, "/api/transactions?month=private");
        get(asha, "/api/private-path");
        assertThat(requests(output)).hasSize(4);
        assertThat(requests(output).get(0)).contains(" INFO ")
                .containsPattern("method=POST route=/api/transactions status=201 code=- ms=\\d+ userId=" + asha.id());
        assertThat(requests(output).get(1))
                .contains("method=PATCH route=/api/transactions/{id} status=409 code=STALE_VERSION");
        assertThat(requests(output).get(2)).contains("route=/api/transactions status=400 code=INVALID_PARAMETER");
        assertThat(requests(output).get(3)).contains("route=none status=404 code=NOT_FOUND");
    }

    @Test
    void failedLoginsAreLoggedWithoutTheEmail(CapturedOutput output) {
        user("asha");
        call("asha@example.test", "private", HttpMethod.GET, "/api/me", null);
        get(null, "/api/me");
        assertThat(output.getAll()).containsOnlyOnce("login failed");
        assertThat(requests(output).get(0)).contains("status=401 code=LOGIN_FAILED").contains("userId=-");
        assertThat(requests(output).get(1)).contains("status=401 code=LOGIN_REQUIRED");
    }

    @Test
    void aRefusalWithoutABodyStillHasACode(CapturedOutput output) throws Exception {
        filter.doFilter(new MockHttpServletRequest("GET", "/x"), new MockHttpServletResponse(),
                (request, response) -> ((jakarta.servlet.http.HttpServletResponse) response).sendError(400));
        assertThat(requests(output)).singleElement().asString().contains("status=400 code=BAD_REQUEST");
    }

    @Test
    void aRefusedOriginIsLoggedAsForbidden(CapturedOutput output) throws Exception {
        mvc.perform(request(HttpMethod.GET, "/api/me").header("Origin", "https://other.example.test"));
        assertThat(requests(output)).singleElement().asString().contains("status=403 code=FORBIDDEN");
    }

    @Test
    void healthChecksAreQuiet(CapturedOutput output) {
        assertThat(get(null, "/actuator/health").status()).isEqualTo(200);
        assertThat(requests(output)).isEmpty();
    }

    @Test
    void anUnexpectedErrorNamesThePlaceInOurCode(CapturedOutput output) {
        TestUser asha = user("asha");
        jdbc.sql("alter table friend rename to hidden").update();
        try {
            assertThat(post(asha, "/api/friends", "{\"name\": \"private name\"}").status()).isEqualTo(500);
        } finally {
            jdbc.sql("alter table hidden rename to friend").update();
        }
        assertThat(output.getAll()).contains("request failed code=UNEXPECTED_ERROR", "cause=PSQLException",
                "at=com.spendsense.ledger.friend.FriendService.add(FriendService.java:");
        assertThat(requests(output)).singleElement().asString().contains("ERROR").contains("status=500");
    }

    @Test
    void anErrorInAFilterIsAnsweredAndNotPassedOn(CapturedOutput output) throws Exception {
        var response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/x"), response, (request, reply) -> {
            throw new IllegalStateException("private");
        });
        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentAsString()).contains("UNEXPECTED_ERROR").doesNotContain("private");

        var started = new MockHttpServletResponse();
        assertThatThrownBy(() -> filter.doFilter(new MockHttpServletRequest("GET", "/x"), started, (request, reply) -> {
            reply.flushBuffer();
            throw new IllegalStateException("private");
        })).hasNoCause().hasMessageNotContaining("private");
        assertThat(output.getAll()).contains("error=IllegalStateException");
    }

    @Test
    void changesToUsersAndMailboxesAreLoggedById(CapturedOutput output) {
        TestUser admin = admin("admin");
        TestUser asha = user("asha");
        long mailbox = post(admin, "/api/admin/mailboxes",
                "{\"userId\": " + asha.id() + ", \"mailboxId\": \"private-box\"}").id();
        delete(admin, "/api/admin/mailboxes/" + mailbox);
        patch(admin, "/api/admin/users/" + asha.id(), "{\"active\": true}");
        put(asha, "/api/me/password", "{\"currentPassword\": \"" + PASSWORD + "\", \"newPassword\": \"private\"}");
        call(asha.email(), "private", HttpMethod.DELETE, "/api/me", null);
        assertThat(output.getAll()).contains("user created id=" + asha.id() + " role=USER",
                "mailbox mapped id=" + mailbox + " userId=" + asha.id(), "mailbox unmapped id=" + mailbox,
                "user changed id=" + asha.id() + " active=true", "password changed id=" + asha.id(),
                "user deleted id=" + asha.id());
    }

    private MockHttpServletResponse send(String id, String path) throws Exception {
        var request = request(HttpMethod.GET, path);
        if (jdbc.sql("select count(*) from users").query(Long.class).single() == 0) {
            user("asha");
        }
        request.with(httpBasic("asha@example.test", PASSWORD));
        if (id != null) {
            request.header("X-Request-Id", id);
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private static List<String> requests(CapturedOutput output) {
        return output.getAll().lines().filter(line -> line.contains("request method=")).toList();
    }
}
