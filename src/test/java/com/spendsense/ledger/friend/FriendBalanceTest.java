package com.spendsense.ledger.friend;

import com.spendsense.ledger.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

class FriendBalanceTest extends IntegrationTest {

    private TestUser asha;
    private long ravi;
    private long meena;

    @BeforeEach
    void createFriends() {
        asha = user("asha");
        ravi = friend("Ravi");
        meena = friend("Meena");
    }

    @Test
    void managesFriends() {
        assertThat(post(asha, "/api/friends", "{\"name\": \"Ravi\"}").status()).isEqualTo(409);
        assertThat(post(asha, "/api/friends", "{\"name\": \" \"}").status()).isEqualTo(400);
        assertThat(patch(asha, "/api/friends/" + ravi, "{\"name\": \"Meena\"}").status()).isEqualTo(409);
        assertThat(patch(asha, "/api/friends/" + ravi, "{\"name\": \" \"}").status()).isEqualTo(400);

        split(expense("900"), share(ravi, "300"));
        Reply changed = patch(asha, "/api/friends/" + ravi, "{\"name\": \"Ravi K\", \"active\": false}");
        assertThat(changed.text("name")).isEqualTo("Ravi K");
        assertThat(changed.body().get("active").asBoolean()).isFalse();
        assertThat(changed.text("balance")).isEqualTo("300.00");
        assertThat(get(asha, "/api/friends").content().valueStream().map(f -> f.get("name").asString()))
                .containsExactly("Meena", "Ravi K");
    }

    @Test
    void replacesAndClearsShares() {
        long id = expense("900");
        Reply first = split(id, share(ravi, "300"), share(meena, "200"));
        assertThat(first.status()).isEqualTo(200);
        assertThat(first.text("myShare")).isEqualTo("400.00");
        assertThat(first.body().get("splits")).hasSize(2);

        Reply second = split(id, share(ravi, "900"));
        assertThat(second.text("myShare")).isEqualTo("0.00");
        assertThat(second.body().get("splits")).hasSize(1);
        assertThat(balance(meena)).isEqualTo("0.00");

        assertThat(split(id).text("myShare")).isEqualTo("900.00");
        assertThat(count("split")).isZero();
    }

    @Test
    void rejectsSharesThatBreakARuleAndKeepsTheOldOnes() {
        long id = expense("900");
        split(id, share(ravi, "300"));

        assertThat(split(id, share(ravi, "500"), share(meena, "400.01")).status()).isEqualTo(409);
        assertThat(split(id, share(ravi, "1"), share(ravi, "2")).status()).isEqualTo(400);
        assertThat(split(id, share(ravi, "0")).status()).isEqualTo(400);
        assertThat(split(id, share(ravi, "-1")).status()).isEqualTo(400);
        assertThat(split(id, share(999999, "1")).status()).isEqualTo(404);
        assertThat(split(id, "null").status()).isEqualTo(400);
        assertThat(balance(ravi)).isEqualTo("300.00");

        assertThat(split(credit("900", "INCOME"), share(ravi, "1")).status()).isEqualTo(409);
        assertThat(split(row("TRANSFER", "DEBIT", "900"), share(ravi, "1")).status()).isEqualTo(409);
    }

    @Test
    void editsKeepTheSharesValid() {
        long id = expense("900");
        split(id, share(ravi, "300"));

        assertThat(change(id, "\"kind\": \"TRANSFER\"").status()).isEqualTo(409);
        assertThat(change(id, "\"kind\": \"INCOME\", \"direction\": \"CREDIT\"").status()).isEqualTo(409);
        assertThat(change(id, "\"amount\": \"299.99\"").status()).isEqualTo(409);
        assertThat(get(asha, "/api/transactions/" + id).text("amount")).isEqualTo("900.00");
        assertThat(change(id, "\"amount\": \"300\"").text("myShare")).isEqualTo("0.00");

        assertThat(delete(asha, "/api/transactions/" + id).status()).isEqualTo(204);
        assertThat(count("split")).isZero();
    }

    @Test
    void aSplitRowCannotBecomeAnInvestment() {
        long id = expense("100");
        assertThat(split(id, share(ravi, "40")).status()).isEqualTo(200);
        assertThat(change(id, "\"kind\": \"INVESTMENT\"").text("code")).isEqualTo("ROW_IS_SPLIT");
    }

    @Test
    void recordsAndUndoesARepayment() {
        split(expense("900"), share(ravi, "500"));
        Reply cash = settle(ravi, "300", null);
        assertThat(cash.status()).isEqualTo(201);
        assertThat(cash.text("amount")).isEqualTo("300.00");
        assertThat(balance(ravi)).isEqualTo("200.00");

        settle(ravi, "300", null);
        assertThat(balance(ravi)).isEqualTo("-100.00");

        assertThat(delete(asha, "/api/settlements/" + cash.id()).status()).isEqualTo(204);
        assertThat(balance(ravi)).isEqualTo("200.00");
        assertThat(settle(ravi, "0", null).status()).isEqualTo(400);
    }

    @Test
    void linksRepaymentsToACreditUpToItsAmount() {
        long credit = credit("500", "INCOME");
        jdbc.sql("update txn set status = 'NEW' where id = ?").param(credit).update();

        Reply first = settle(ravi, "300", credit);
        assertThat(first.status()).isEqualTo(201);
        assertThat(status(credit)).isEqualTo("REVIEWED");
        assertThat(settle(ravi, "1", credit).status()).isEqualTo(409);
        assertThat(settle(meena, "200.01", credit).status()).isEqualTo(409);
        assertThat(settle(meena, "200", credit).status()).isEqualTo(201);
        assertThat(count("settlement")).isEqualTo(2);

        assertThat(settle(ravi, "1", expense("10")).status()).isEqualTo(409);

        assertThat(delete(asha, "/api/settlements/" + first.id()).status()).isEqualTo(204);
        assertThat(status(credit)).isEqualTo("REVIEWED");
    }

    @Test
    void editsKeepLinkedRepaymentsValid() {
        long credit = credit("500", "TRANSFER");
        long settlement = settle(ravi, "300", credit).id();
        int version = get(asha, "/api/transactions/" + credit).body().get("version").asInt();
        String path = "/api/transactions/" + credit;

        assertThat(patch(asha, path, "{\"version\": " + version + ", \"amount\": \"299\"}").status()).isEqualTo(409);
        assertThat(patch(asha, path, "{\"version\": " + version + ", \"direction\": \"DEBIT\"}").status())
                .isEqualTo(409);
        assertThat(delete(asha, path).status()).isEqualTo(409);

        delete(asha, "/api/settlements/" + settlement);
        assertThat(delete(asha, path).status()).isEqualTo(204);
    }

    @Test
    void twoRepaymentsAtOnceCannotExceedTheRow() throws Exception {
        for (int round = 0; round < 5; round++) {
            long credit = credit("500", "INCOME");
            List<Callable<Integer>> both = List.of(() -> settle(ravi, "300", credit).status(),
                    () -> settle(meena, "300", credit).status());
            try (var threads = Executors.newFixedThreadPool(2)) {
                var results = threads.invokeAll(both);
                assertThat(List.of(results.get(0).get(), results.get(1).get()))
                        .containsExactlyInAnyOrder(201, 409);
            }
        }
    }

    @Test
    void showsTheHistoryNewestFirst() {
        long id = expense("900");
        split(id, share(ravi, "300"));
        settle(ravi, "50", null);
        long later = post(asha, "/api/transactions", """
                {"kind": "EXPENSE", "direction": "DEBIT", "amount": "40", "txnDate": "2026-12-20"}""").id();
        split(later, share(ravi, "20"));
        split(expense("10"), share(meena, "5"));

        JsonNode items = get(asha, "/api/friends/" + ravi + "/history").content();
        assertThat(items.valueStream().map(i -> i.get("type").asString() + " " + i.get("date").asString() + " "
                + i.get("amount").asString())).containsExactly("SHARE 2026-12-20 20.00",
                "SETTLEMENT 2026-12-10 50.00", "SHARE 2026-12-05 300.00");
        assertThat(items.get(2).get("txnId").asLong()).isEqualTo(id);
        assertThat(get(asha, "/api/friends/" + ravi + "/history?size=1&page=1").content().get(0).get("type")
                .asString()).isEqualTo("SETTLEMENT");
    }

    private long friend(String name) {
        return post(asha, "/api/friends", "{\"name\": \"" + name + "\"}").id();
    }

    private long expense(String amount) {
        return row("EXPENSE", "DEBIT", amount);
    }

    private long credit(String amount, String kind) {
        return row(kind, "CREDIT", amount);
    }

    private long row(String kind, String direction, String amount) {
        return post(asha, "/api/transactions", "{\"kind\": \"" + kind + "\", \"direction\": \"" + direction
                + "\", \"amount\": \"" + amount + "\", \"txnDate\": \"2026-12-05\"}").id();
    }

    private static String share(long friend, String amount) {
        return "{\"friendId\": " + friend + ", \"amount\": \"" + amount + "\"}";
    }

    private Reply split(long id, String... shares) {
        return put(asha, "/api/transactions/" + id + "/splits", "[" + String.join(",", shares) + "]");
    }

    private Reply settle(long friend, String amount, Long txn) {
        return post(asha, "/api/settlements", "{\"friendId\": " + friend + ", \"amount\": \"" + amount
                + "\", \"txnId\": " + txn + ", \"settledOn\": \"2026-12-10\"}");
    }

    private Reply change(long id, String fields) {
        return patch(asha, "/api/transactions/" + id, "{\"version\": 0, " + fields + "}");
    }

    private String balance(long friend) {
        return get(asha, "/api/friends").content().valueStream().filter(f -> f.get("id").asLong() == friend)
                .findFirst().orElseThrow().get("balance").asString();
    }

    private String status(long id) {
        return get(asha, "/api/transactions/" + id).text("status");
    }
}
