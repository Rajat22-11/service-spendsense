package com.spendsense.ledger.common;

import com.spendsense.ledger.IntegrationTest;
import com.spendsense.ledger.ingest.EventImporter;
import com.spendsense.ledger.ingest.TestEvents;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** The reasons a UI can act on. 401 is in SecurityTest, 503 in OutageTest. */
class ApiErrorTest extends IntegrationTest {

    private static final String MANUAL = "{\"kind\": \"%s\", \"direction\": \"%s\", \"amount\": \"100.00\", "
            + "\"txnDate\": \"2026-12-05\"}";

    @Autowired
    private EventImporter importer;
    private TestUser asha;

    @BeforeEach
    void login() {
        asha = user("asha");
    }

    @Test
    void codesOfTransactions() {
        long row = add("EXPENSE", "DEBIT");
        String path = "/api/transactions/" + row;
        assertProblem(get(asha, "/api/transactions/999"), 404, "NOT_FOUND", "/api/transactions/999");
        assertProblem(patch(asha, path, "{\"version\": 7}"), 409, "STALE_VERSION", path);
        assertProblem(patch(asha, path, "{\"version\": 0, \"status\": \"NEW\"}"), 400, "INVALID_STATUS", path);
        assertProblem(patch(asha, path, "{\"version\": 0, \"kind\": \"INCOME\"}"), 400, "KIND_DIRECTION_MISMATCH",
                path);

        TestEvents.store(importer, TestEvents.debit("asha", "d"));
        long bank = get(asha, "/api/transactions?status=NEW").content().get(0).get("id").asLong();
        String bankPath = "/api/transactions/" + bank;
        assertProblem(patch(asha, bankPath, "{\"version\": 0, \"amount\": \"1\"}"), 409, "BANK_FACT_READ_ONLY",
                bankPath);
        assertProblem(delete(asha, bankPath), 409, "BANK_ROW_NOT_DELETABLE", bankPath);
    }

    @Test
    void codesOfSplitsAndRepayments() {
        long ravi = post(asha, "/api/friends", "{\"name\": \"Ravi\"}").id();
        long debit = add("EXPENSE", "DEBIT");
        long credit = add("INCOME", "CREDIT");
        String splits = "/api/transactions/" + debit + "/splits";
        String share = "{\"friendId\": " + ravi + ", \"amount\": \"%s\"}";
        String one = share.formatted("60");

        assertProblem(put(asha, splits, "[" + one + "," + one + "]"), 400, "DUPLICATE_SHARE", splits);
        assertProblem(put(asha, splits, "[" + share.formatted("100.01") + "]"), 409, "SHARES_EXCEED_AMOUNT", splits);
        String onCredit = "/api/transactions/" + credit + "/splits";
        assertProblem(put(asha, onCredit, "[" + one + "]"), 409, "NOT_AN_EXPENSE", onCredit);
        assertThat(put(asha, splits, "[" + one + "]").status()).isEqualTo(200);
        String debitPath = "/api/transactions/" + debit;
        assertProblem(patch(asha, debitPath, "{\"version\": 0, \"kind\": \"TRANSFER\"}"), 409, "ROW_IS_SPLIT",
                debitPath);

        String repayments = "/api/settlements";
        assertProblem(post(asha, repayments, repayment(ravi, debit, "5")), 409, "NOT_A_CREDIT", repayments);
        assertProblem(post(asha, repayments, repayment(ravi, credit, "100.01")), 409, "REPAYMENTS_EXCEED_AMOUNT",
                repayments);
        assertThat(post(asha, repayments, repayment(ravi, credit, "5")).status()).isEqualTo(201);
        assertProblem(post(asha, repayments, repayment(ravi, credit, "5")), 409, "REPAYMENT_EXISTS", repayments);
        String creditPath = "/api/transactions/" + credit;
        assertProblem(delete(asha, creditPath), 409, "ROW_HAS_REPAYMENTS", creditPath);
    }

    @Test
    void codesOfUsersAndAdmins() {
        TestUser admin = admin("admin");
        String change = "{\"currentPassword\": \"%s\", \"newPassword\": \"%s\"}";
        String password = "/api/me/password";
        assertProblem(put(asha, password, change.formatted("wrong", "x")), 400, "WRONG_CURRENT_PASSWORD", password);
        assertProblem(put(asha, password, change.formatted(PASSWORD, "x".repeat(73))), 400, "INVALID_PASSWORD",
                password);
        assertProblem(get(asha, "/api/admin/users"), 403, "FORBIDDEN", "/api/admin/users");
        String mailboxes = "/api/admin/mailboxes";
        assertProblem(post(admin, mailboxes, "{\"userId\": 1, \"mailboxId\": \"asha\"}"), 409, "MAILBOX_TAKEN",
                mailboxes);
        TestEvents.store(importer, TestEvents.debit("nobody", "d"));
        String retry = "/api/admin/ingestion-failures/1/retry";
        assertProblem(post(admin, retry, null), 409, "EVENT_STILL_REJECTED", retry);
        assertThat(problemOf(() -> users.create("ASHA@example.test", PASSWORD, "Other"))).isEqualTo(
                ErrorCode.EMAIL_TAKEN);
    }

    @Test
    void namesAlreadyUsed() {
        for (String path : new String[]{"/api/friends", "/api/categories"}) {
            String body = "{\"name\": \"%s\", \"kind\": \"EXPENSE\"}";
            assertThat(post(asha, path, body.formatted("Ravi")).status()).isEqualTo(201);
            long other = post(asha, path, body.formatted("Meera")).id();
            Reply added = post(asha, path, body.formatted("Ravi"));
            assertProblem(added, 409, "NAME_TAKEN", path);
            assertProblem(patch(asha, path + "/" + other, "{\"name\": \"Ravi\"}"), 409, "NAME_TAKEN",
                    path + "/" + other);
            assertThat(added.body().toString()).doesNotContain("_key", "Ravi");
        }
    }

    @Test
    void anyOtherConstraintIsAConflict() {
        jdbc.sql("alter table friend add constraint test_only check (name <> 'Blocked')").update();
        try {
            Reply reply = post(asha, "/api/friends", "{\"name\": \"Blocked\"}");
            assertProblem(reply, 409, "CONFLICT", "/api/friends");
            assertThat(reply.body().toString()).doesNotContain("test_only", "Blocked");
        } finally {
            jdbc.sql("alter table friend drop constraint test_only").update();
        }
    }

    @Test
    void invalidBodiesNameTheFields() {
        String path = "/api/transactions";
        Reply reply = post(asha, path, "{\"kind\": \"EXPENSE\", \"direction\": \"DEBIT\", \"amount\": \"-41\"}");
        assertProblem(reply, 400, "VALIDATION_FAILED", path);
        assertThat(reply.body().get("errors").propertyNames()).containsExactlyInAnyOrder("amount", "txnDate");
        assertThat(reply.body().toString()).doesNotContain("41");

        assertField(post(asha, path, "{\"amount\": \"sample\"}"), "amount", "must be a number");
        assertField(post(asha, path, "{\"txnDate\": \"sample\"}"), "txnDate", "must be a date such as 2026-12-31");
        assertField(post(asha, path, "{\"kind\": \"sample\"}"), "kind", "must be one of EXPENSE, INCOME, REFUND, TRANSFER, INVESTMENT");
        assertField(patch(asha, "/api/friends/1", "{\"active\": \"sample\"}"), "active", "must be true or false");
        assertField(patch(asha, "/api/friends/1", "{\"name\": {\"sample\": 1}}"), "name", "has the wrong type");
    }

    @Test
    void invalidElementsAreNamedByTheirPosition() {
        String path = "/api/transactions/1/splits";
        String good = "{\"friendId\": 1, \"amount\": \"1\"}";
        assertField(put(asha, path, "[" + good + ", {\"friendId\": 2, \"amount\": \"0\"}]"), "[1].amount",
                "must be greater than 0");
        assertField(put(asha, path, "[" + good + ", {\"friendId\": 2, \"amount\": \"sample\"}]"), "[1].amount",
                "must be a number");
        assertField(put(asha, path, "[" + good + ", null]"), "[1]", "must not be null");
    }

    @Test
    void invalidParametersAreNamed() {
        assertParameter("/api/summary", "month", "is required");
        assertParameter("/api/summary?month=sample", "month", "must be a month such as 2026-12");
        assertParameter("/api/transactions?status=sample", "status", "must be one of NEW, REVIEWED, IGNORED");
        assertParameter("/api/transactions?accountId=sample", "accountId", "must be a number");
        Reply id = get(asha, "/api/friends/sample/history");
        assertThat(id.text("code")).isEqualTo("INVALID_PARAMETER");
        assertThat(id.body().get("errors").get("id").asString()).isEqualTo("must be a number");
    }

    @Test
    void unreadableBodies() {
        for (String body : new String[]{"not json", "{\"name\": \"x\"", "[]", ""}) {
            Reply reply = post(asha, "/api/friends", body);
            assertThat(reply.status()).as(body).isEqualTo(400);
            assertThat(reply.text("code")).as(body).isEqualTo("MALFORMED_BODY");
        }
        assertProblem(post(asha, "/api/friends", null), 400, "MALFORMED_BODY", "/api/friends");
    }

    @Test
    void errorsOutsideTheControllers() throws Exception {
        assertProblem(get(asha, "/api/unknown"), 404, "NOT_FOUND", "/api/unknown");
        assertProblem(delete(asha, "/api/summary"), 405, "METHOD_NOT_ALLOWED", "/api/summary");
        assertProblem(get(asha, "/error"), 404, "NOT_FOUND", "/error");
        assertProblem(send(request(HttpMethod.POST, "/api/friends").contentType("text/plain").content("x")), 415,
                "UNSUPPORTED_MEDIA_TYPE", "/api/friends");
        assertProblem(send(request(HttpMethod.GET, "/api/me").accept("image/png")), 406, "NOT_ACCEPTABLE", "/api/me");

        // What the container does after sendError.
        assertProblem(send(request(HttpMethod.GET, "/error")
                .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 400)
                .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/api/refused")
                .with(request -> {
                    request.setDispatcherType(DispatcherType.ERROR);
                    request.setAttribute(Problems.REQUEST_ID, "from-the-first-pass");
                    return request;
                })), 400, "BAD_REQUEST", "/api/refused");
    }

    @Test
    void unexpectedErrorsSayNothingAboutTheCause() {
        jdbc.sql("alter table card_statement rename to hidden").update();
        try {
            Reply reply = get(asha, "/api/statements");
            assertProblem(reply, 500, "UNEXPECTED_ERROR", "/api/statements");
            assertThat(reply.body().toString()).doesNotContain("card_statement", "SQL", "Exception");
        } finally {
            jdbc.sql("alter table hidden rename to card_statement").update();
        }
    }

    @Test
    void aStaleRowFoundOnlyWhileSavingIsStaleToo() {
        var request = new MockHttpServletRequest("PATCH", "/api/transactions/1");
        var problem = new ApiExceptionHandler().stale(
                new org.springframework.dao.OptimisticLockingFailureException("private"), request);
        assertThat(problem.getProperties()).containsEntry("code", ErrorCode.STALE_VERSION);
        assertThat(problem.getDetail()).doesNotContain("private");
    }

    private long add(String kind, String direction) {
        return post(asha, "/api/transactions", MANUAL.formatted(kind, direction)).id();
    }

    private static String repayment(long friend, long row, String amount) {
        return "{\"friendId\": " + friend + ", \"txnId\": " + row + ", \"amount\": \"" + amount
                + "\", \"settledOn\": \"2026-12-06\"}";
    }

    private Reply send(MockHttpServletRequestBuilder request) throws Exception {
        MockHttpServletResponse response = mvc.perform(request.with(httpBasic(asha.email(), PASSWORD))).andReturn()
                .getResponse();
        return new Reply(response.getStatus(), json.readTree(response.getContentAsString()), response);
    }

    private static ErrorCode problemOf(Runnable call) {
        try {
            call.run();
            return null;
        } catch (ApiException e) {
            return e.code();
        }
    }

    private void assertParameter(String path, String name, String reason) {
        Reply reply = get(asha, path);
        assertProblem(reply, 400, "INVALID_PARAMETER", path.split("\\?")[0]);
        assertThat(reply.body().get("errors").toString()).isEqualTo("{\"" + name + "\":\"" + reason + "\"}");
    }

    /** One invalid field, and no trace of the value sent, which is always "sample". */
    private static void assertField(Reply reply, String name, String reason) {
        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.text("code")).isEqualTo("VALIDATION_FAILED");
        assertThat(reply.body().get("errors").toString()).isEqualTo("{\"" + name + "\":\"" + reason + "\"}");
        assertThat(reply.body().toString()).doesNotContain("sample");
    }

    private static void assertProblem(Reply reply, int status, String code, String instance) {
        assertThat(reply.status()).as(code).isEqualTo(status);
        assertThat(reply.raw().getContentType()).startsWith("application/problem+json");
        assertThat(reply.body().get("status").asInt()).isEqualTo(status);
        assertThat(reply.text("code")).isEqualTo(code);
        assertThat(reply.text("detail")).isNotBlank();
        assertThat(reply.text("instance")).isEqualTo(instance);
        assertThat(reply.text("requestId")).isNotBlank();
    }
}
