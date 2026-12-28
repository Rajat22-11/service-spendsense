package com.spendsense.ledger.summary;

import com.spendsense.ledger.IntegrationTest;
import com.spendsense.ledger.ingest.EventImporter;
import com.spendsense.ledger.ingest.TestEvents;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class SummaryTest extends IntegrationTest {

    @Autowired
    private EventImporter importer;

    private TestUser asha;
    private long ravi;
    private long meena;

    @BeforeEach
    void createUser() {
        asha = user("asha");
        ravi = post(asha, "/api/friends", "{\"name\": \"Ravi\"}").id();
        meena = post(asha, "/api/friends", "{\"name\": \"Meena\"}").id();
    }

    @Test
    void anEmptyMonthIsZero() {
        Reply reply = get(asha, "/api/summary?month=2026-12");
        assertThat(reply.text("month")).isEqualTo("2026-12");
        assertTotals(reply, "0.00", "0.00", "0.00", "0.00");
        assertThat(reply.text("friendsOwe")).isEqualTo("0.00");
        assertThat(reply.body().get("newCount").asInt()).isZero();
        assertThat(reply.body().get("byCategory")).isEmpty();
    }

    @Test
    void theMonthIsRequiredAndValid() {
        assertThat(get(asha, "/api/summary").status()).isEqualTo(400);
        assertThat(get(asha, "/api/summary?month=2026-13").status()).isEqualTo(400);
    }

    @Test
    void countsTheOwnShareAndRefundsAndNoTransfersOrIgnoredRows() {
        long dinner = row("EXPENSE", "DEBIT", "900", "2026-12-05");
        split(dinner, "300", "200");
        row("REFUND", "CREDIT", "150", "2026-12-06");
        row("TRANSFER", "DEBIT", "5000", "2026-12-07");
        row("TRANSFER", "CREDIT", "5000", "2026-12-07");
        long ignored = row("EXPENSE", "DEBIT", "70", "2026-12-08");
        patch(asha, "/api/transactions/" + ignored, "{\"version\": 0, \"status\": \"IGNORED\"}");

        assertTotals(december(), "400.00", "150.00", "250.00", "0.00");
    }

    @Test
    void reportsInvestmentsOnTheirOwn() {
        row("EXPENSE", "DEBIT", "400", "2026-12-05");
        row("INVESTMENT", "DEBIT", "650", "2026-12-06");
        row("INVESTMENT", "CREDIT", "100", "2027-01-06");
        long ignored = row("INVESTMENT", "DEBIT", "70", "2026-12-08");
        patch(asha, "/api/transactions/" + ignored, "{\"version\": 0, \"status\": \"IGNORED\"}");

        assertTotals(december(), "400.00", "0.00", "400.00", "0.00");
        assertThat(december().text("invested")).isEqualTo("650.00");
        assertThat(december().body().get("byCategory")).hasSize(1);
        Reply january = get(asha, "/api/summary?month=2027-01");
        assertThat(january.text("invested")).isEqualTo("-100.00");
        assertThat(january.text("income")).isEqualTo("0.00");
    }

    @Test
    void netSpendCanBeNegative() {
        row("REFUND", "CREDIT", "150", "2026-12-06");
        assertTotals(december(), "0.00", "150.00", "-150.00", "0.00");
    }

    @Test
    void eachRowCountsInItsOwnMonth() {
        row("EXPENSE", "DEBIT", "1", "2026-11-30");
        row("EXPENSE", "DEBIT", "2", "2026-12-01");
        row("EXPENSE", "DEBIT", "4", "2026-12-31");
        row("EXPENSE", "DEBIT", "8", "2027-01-01");
        assertThat(get(asha, "/api/summary?month=2026-11").text("spent")).isEqualTo("1.00");
        assertThat(december().text("spent")).isEqualTo("6.00");
        assertThat(get(asha, "/api/summary?month=2027-01").text("spent")).isEqualTo("8.00");
    }

    @Test
    void repaymentsAreNotIncome() {
        row("INCOME", "CREDIT", "50000", "2026-12-01");
        long shared = row("INCOME", "CREDIT", "500", "2026-12-02");
        settle(ravi, "300", shared);
        settle(meena, "150", shared);
        long transfer = row("TRANSFER", "CREDIT", "100", "2026-12-03");
        settle(ravi, "100", transfer);
        settle(ravi, "25", null);

        assertThat(december().text("income")).isEqualTo("50050.00");
    }

    @Test
    void theCategoriesAddUpToSpent() {
        long food = category("Groceries");
        long travel = category("Travel");
        categorised(food, row("EXPENSE", "DEBIT", "100", "2026-12-01"));
        long split = row("EXPENSE", "DEBIT", "900", "2026-12-02");
        categorised(food, split);
        split(split, "300", "200");
        categorised(travel, row("EXPENSE", "DEBIT", "50", "2026-12-03"));
        row("EXPENSE", "DEBIT", "7", "2026-12-04");
        categorised(travel, row("REFUND", "CREDIT", "20", "2026-12-04"));

        Reply reply = december();
        JsonNode entries = reply.body().get("byCategory");
        assertThat(entries.valueStream().map(e -> e.get("name").asString("none") + " " + e.get("spent").asString()))
                .containsExactly("Groceries 500.00", "Travel 50.00", "none 7.00");
        assertThat(entries.valueStream().map(e -> new BigDecimal(e.get("spent").asString()))
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(reply.text("spent"));
    }

    @Test
    void countsNewRowsAndWhatFriendsOweNow() {
        for (int i = 0; i < 3; i++) {
            TestEvents.store(importer, TestEvents.debit("asha", "k" + i));
        }
        TestEvents.store(importer, TestEvents.set(TestEvents.debit("asha", "nov"),
                "transaction.transactionDate", "2026-11-05"));
        split(row("EXPENSE", "DEBIT", "900", "2026-06-05"), "300", "200");
        settle(meena, "300", null);

        Reply reply = december();
        assertThat(reply.body().get("newCount").asInt()).isEqualTo(3);
        // Meena paid 100 too much, which does not reduce what Ravi owes.
        assertThat(reply.text("friendsOwe")).isEqualTo("300.00");
    }

    @Test
    void statementsAreListedAndMoveNoMoney() {
        row("EXPENSE", "DEBIT", "10", "2026-12-01");
        String before = december().body().toString();
        TestEvents.store(importer, TestEvents.statement("asha", "2026-10"));
        TestEvents.store(importer, TestEvents.statement("asha", "2026-12"));
        TestEvents.store(importer, TestEvents.statement("asha", "2026-11"));

        JsonNode statements = get(asha, "/api/statements").content();
        assertThat(statements.valueStream().map(s -> s.get("period").asString()))
                .containsExactly("2026-12", "2026-11", "2026-10");
        assertThat(statements.get(0).get("totalDue").asString()).isEqualTo("14847.95");
        assertThat(statements.get(0).get("minimumDue").asString()).isEqualTo("789.46");
        assertThat(statements.get(0).get("dueDate").asString()).isEqualTo("2027-01-02");
        assertThat(december().body().toString()).isEqualTo(before);
    }

    private Reply december() {
        return get(asha, "/api/summary?month=2026-12");
    }

    private static void assertTotals(Reply reply, String spent, String refunds, String net, String income) {
        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.text("spent")).isEqualTo(spent);
        assertThat(reply.text("refunds")).isEqualTo(refunds);
        assertThat(reply.text("netSpend")).isEqualTo(net);
        assertThat(reply.text("income")).isEqualTo(income);
    }

    private long row(String kind, String direction, String amount, String date) {
        return post(asha, "/api/transactions", "{\"kind\": \"" + kind + "\", \"direction\": \"" + direction
                + "\", \"amount\": \"" + amount + "\", \"txnDate\": \"" + date + "\"}").id();
    }

    private void split(long id, String forRavi, String forMeena) {
        assertThat(put(asha, "/api/transactions/" + id + "/splits", "[{\"friendId\": " + ravi + ", \"amount\": \""
                + forRavi + "\"}, {\"friendId\": " + meena + ", \"amount\": \"" + forMeena + "\"}]").status())
                .isEqualTo(200);
    }

    private void settle(long friend, String amount, Long txn) {
        assertThat(post(asha, "/api/settlements", "{\"friendId\": " + friend + ", \"amount\": \"" + amount
                + "\", \"txnId\": " + txn + ", \"settledOn\": \"2026-12-10\"}").status()).isEqualTo(201);
    }

    private long category(String name) {
        return jdbc.sql("select id from category where user_id = ? and name = ?").params(asha.id(), name)
                .query(Long.class).single();
    }

    private void categorised(long category, long id) {
        assertThat(patch(asha, "/api/transactions/" + id, "{\"version\": 0, \"categoryId\": " + category + "}")
                .status()).isEqualTo(200);
    }
}
