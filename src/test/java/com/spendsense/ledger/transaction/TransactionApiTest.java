package com.spendsense.ledger.transaction;

import com.spendsense.ledger.IntegrationTest;
import com.spendsense.ledger.ingest.EventImporter;
import com.spendsense.ledger.ingest.TestEvents;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

import java.util.List;

import static com.spendsense.ledger.ingest.TestEvents.credit;
import static com.spendsense.ledger.ingest.TestEvents.debit;
import static com.spendsense.ledger.ingest.TestEvents.set;
import static org.assertj.core.api.Assertions.assertThat;

class TransactionApiTest extends IntegrationTest {

    private static final String CASH = """
            {"kind": "EXPENSE", "direction": "DEBIT", "amount": "80.5", "txnDate": "2026-12-07",
             "counterpartyName": "Tea stall", "note": "cash"}""";

    @Autowired
    private EventImporter importer;

    private TestUser asha;

    @BeforeEach
    void createUser() {
        asha = user("asha");
    }

    @Test
    void filtersAndSorts() {
        store(set(debit("asha", "nov"), "transaction.transactionDate", "2026-11-30"));
        store(set(debit("asha", "dec-1"), "transaction.transactionDate", "2026-12-01"));
        store(set(credit("asha", "dec-31"), "transaction.transactionDate", "2026-12-31"));
        store(TestEvents.card(set(debit("asha", "jan"), "transaction.transactionDate", "2027-01-01"), "1234", "PIXEL"));
        long groceries = category("Groceries");
        long nov = id("nov");
        assertThat(change(nov, "\"status\": \"REVIEWED\", \"categoryId\": " + groceries).status()).isEqualTo(200);

        assertThat(ids("")).containsExactly(id("jan"), id("dec-31"), id("dec-1"), nov);
        assertThat(ids("?month=2026-12")).containsExactly(id("dec-31"), id("dec-1"));
        assertThat(ids("?month=2026-12&status=NEW&kind=EXPENSE")).containsExactly(id("dec-1"));
        assertThat(ids("?status=REVIEWED")).containsExactly(nov);
        assertThat(ids("?kind=INCOME")).containsExactly(id("dec-31"));
        assertThat(ids("?categoryId=" + groceries)).containsExactly(nov);
        long card = jdbc.sql("select id from account where last4 = '1234'").query(Long.class).single();
        assertThat(ids("?accountId=" + card)).containsExactly(id("jan"));
    }

    @Test
    void pagesAndIgnoresAForeignSort() {
        for (int i = 0; i < 3; i++) {
            store(debit("asha", "k" + i));
        }
        assertThat(ids("?size=2")).containsExactly(id("k2"), id("k1"));
        assertThat(ids("?size=2&page=1&sort=nonsense")).containsExactly(id("k0"));
        JsonNode page = get(asha, "/api/transactions?size=1000").body().get("page");
        assertThat(page.get("size").asInt()).isEqualTo(100);
        assertThat(page.get("totalElements").asInt()).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(strings = {"month=2026-13", "month=december", "status=OLD", "kind=GIFT", "accountId=x"})
    void rejectsInvalidFilters(String filter) {
        assertThat(get(asha, "/api/transactions?" + filter).status()).isEqualTo(400);
    }

    @Test
    void showsOneRow() {
        store(set(debit("asha", "k1"), "transaction.amount", "1234.1"));
        Reply reply = get(asha, "/api/transactions/" + id("k1"));
        assertThat(reply.body().get("amount").isString()).isTrue();
        assertThat(reply.text("amount")).isEqualTo("1234.10");
        assertThat(reply.text("myShare")).isEqualTo("1234.10");
        assertThat(reply.text("txnDate")).isEqualTo("2026-12-05");
        assertThat(reply.text("occurredAt")).isEqualTo("2026-12-05T15:30:00+05:30");
        assertThat(reply.body().get("splits")).isEmpty();
        assertThat(reply.body().get("version").asInt()).isZero();
        assertThat(reply.body().toString()).doesNotContain("dedupe", "userId");
    }

    @Test
    void reviewsABankRow() {
        store(debit("asha", "k1"));
        Reply reply = change(id("k1"), "\"categoryId\": " + category("Travel")
                + ", \"note\": \"trip\", \"kind\": \"TRANSFER\", \"status\": \"REVIEWED\"");
        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.text("note")).isEqualTo("trip");
        assertThat(reply.text("kind")).isEqualTo("TRANSFER");
        assertThat(reply.text("status")).isEqualTo("REVIEWED");
        assertThat(reply.text("amount")).isEqualTo("1234.10");
        assertThat(reply.text("referenceNo")).isEqualTo("400000000001");
        assertThat(reply.body().get("version").asInt()).isOne();

        Reply cleared = patch(asha, "/api/transactions/" + id("k1"), "{\"version\": 1, \"note\": \"\"}");
        assertThat(cleared.body().get("note").isNull()).isTrue();
        assertThat(cleared.text("kind")).isEqualTo("TRANSFER");
        assertThat(cleared.body().get("categoryId").asLong()).isEqualTo(category("Travel"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"amount\": \"1.00\"", "\"direction\": \"CREDIT\"", "\"txnDate\": \"2026-12-01\"",
            "\"referenceNo\": \"1\"", "\"counterpartyName\": \"x\""})
    void bankFactsAreReadOnly(String field) {
        store(debit("asha", "k1"));
        assertThat(change(id("k1"), field).status()).isEqualTo(409);
        assertThat(jdbc.sql("select version from txn").query(Long.class).single()).isZero();
    }

    @Test
    void rejectsInvalidReviews() {
        store(credit("asha", "k1"));
        assertThat(change(id("k1"), "\"status\": \"NEW\"").status()).isEqualTo(400);
        assertThat(change(id("k1"), "\"kind\": \"EXPENSE\"").status()).isEqualTo(400);
        assertThat(change(id("k1"), "\"categoryId\": 999999").status()).isEqualTo(404);
        assertThat(patch(asha, "/api/transactions/" + id("k1"), "{\"note\": \"x\"}").status()).isEqualTo(400);
        assertThat(jdbc.sql("select kind || status from txn").query(String.class).single()).isEqualTo("INCOMENEW");
    }

    @Test
    void rejectsAStaleVersion() {
        store(debit("asha", "k1"));
        assertThat(change(id("k1"), "\"note\": \"first\"").status()).isEqualTo(200);
        assertThat(change(id("k1"), "\"note\": \"second\"").status()).isEqualTo(409);
        assertThat(jdbc.sql("select note from txn").query(String.class).single()).isEqualTo("first");
    }

    @Test
    void createsEditsAndDeletesAManualRow() {
        Reply created = post(asha, "/api/transactions", CASH);
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.text("source")).isEqualTo("MANUAL");
        assertThat(created.text("status")).isEqualTo("REVIEWED");
        assertThat(created.text("amount")).isEqualTo("80.50");

        store(debit("asha", "k1"));
        long account = jdbc.sql("select id from account").query(Long.class).single();
        Reply changed = change(created.id(), "\"amount\": \"90\", \"txnDate\": \"2026-12-08\", "
                + "\"direction\": \"CREDIT\", \"kind\": \"REFUND\", \"counterpartyName\": \"Shop\", "
                + "\"counterpartyVpa\": \"shop@okbank\", \"referenceNo\": \"7\", \"accountId\": " + account);
        assertThat(changed.status()).isEqualTo(200);
        assertThat(changed.text("amount")).isEqualTo("90.00");
        assertThat(changed.text("txnDate")).isEqualTo("2026-12-08");
        assertThat(changed.text("direction")).isEqualTo("CREDIT");
        assertThat(changed.text("counterpartyName")).isEqualTo("Shop");
        assertThat(changed.body().get("accountId").asLong()).isEqualTo(account);

        assertThat(delete(asha, "/api/transactions/" + created.id()).status()).isEqualTo(204);
        assertThat(get(asha, "/api/transactions/" + created.id()).status()).isEqualTo(404);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"amount\": \"0\"", "\"amount\": \"-1\"", "\"amount\": \"1.234\"", "\"amount\": null",
            "\"txnDate\": null", "\"direction\": \"CREDIT\"", "\"kind\": 0", "\"kind\": null"})
    void rejectsAnInvalidManualRow(String field) {
        // The last of two equal keys counts.
        String body = CASH.stripTrailing().replaceAll("}$", ", " + field + "}");
        assertThat(post(asha, "/api/transactions", body).status()).isEqualTo(400);
        assertThat(count("txn")).isZero();
    }

    @Test
    void aBankRowCannotBeDeleted() {
        store(debit("asha", "k1"));
        assertThat(delete(asha, "/api/transactions/" + id("k1")).status()).isEqualTo(409);
        assertThat(count("txn")).isOne();
    }

    @Test
    void suggestsACategoryForAManualRow() {
        Reply first = post(asha, "/api/transactions", CASH);
        change(first.id(), "\"categoryId\": " + category("Groceries"));
        assertThat(post(asha, "/api/transactions", CASH).body().get("categoryId").asLong())
                .isEqualTo(category("Groceries"));
    }

    @Test
    void managesCategories() {
        Reply added = post(asha, "/api/categories", "{\"name\": \" Pets \", \"kind\": \"EXPENSE\"}");
        assertThat(added.status()).isEqualTo(201);
        assertThat(added.text("name")).isEqualTo("Pets");
        assertThat(get(asha, "/api/categories").content().get(0).get("name").asString()).isEqualTo("Pets");
        store(debit("asha", "k1"));
        assertThat(change(id("k1"), "\"categoryId\": " + added.id()).status()).isEqualTo(200);

        assertThat(post(asha, "/api/categories", "{\"name\": \"Pets\", \"kind\": \"INCOME\"}").status()).isEqualTo(409);
        assertThat(patch(asha, "/api/categories/" + added.id(), "{\"name\": \"Travel\"}").status()).isEqualTo(409);
        assertThat(patch(asha, "/api/categories/" + added.id(), "{\"name\": \" \"}").status()).isEqualTo(400);
        assertThat(patch(asha, "/api/categories/" + added.id(), "{\"name\": \"Animals\"}").text("name"))
                .isEqualTo("Animals");
        assertThat(post(user("bela"), "/api/categories", "{\"name\": \"Animals\", \"kind\": \"EXPENSE\"}").status())
                .isEqualTo(201);
    }

    @Test
    void listsAndRenamesAccounts() {
        store(debit("asha", "k1"));
        JsonNode account = get(asha, "/api/accounts").content().get(0);
        assertThat(account.get("name").asString()).isEqualTo("HDFC Account 5678");
        String path = "/api/accounts/" + account.get("id").asLong();
        assertThat(patch(asha, path, "{\"name\": \"Salary\"}").text("name")).isEqualTo("Salary");
        assertThat(patch(asha, path, "{}").status()).isEqualTo(400);
        assertThat(get(asha, "/api/accounts").content().get(0).get("name").asString()).isEqualTo("Salary");
    }

    @Test
    void createsAccounts() {
        String cash = """
                {"bank": "CASH", "instrument": "CASH", "name": "Wallet"}""";
        Reply created = post(asha, "/api/accounts", cash);
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.text("balance")).isEqualTo("0.00");
        assertThat(created.body().get("last4").isNull()).isTrue();
        assertThat(post(asha, "/api/accounts", cash).status()).isEqualTo(409);
        String row = CASH.stripTrailing().replaceAll("}$", ", \"accountId\": " + created.id() + "}");
        assertThat(post(asha, "/api/transactions", row).status()).isEqualTo(201);

        assertThat(post(asha, "/api/accounts", """
                {"bank": "BOB", "instrument": "BANK_ACCOUNT", "name": "BOB"}""").body().get("errors").has("last4"))
                .isTrue();
        assertThat(post(asha, "/api/accounts", cash.replace("\"name\"", "\"last4\": \"1111\", \"name\""))
                .status()).isEqualTo(400);
        assertThat(post(asha, "/api/accounts", """
                {"bank": "BOB", "instrument": "BANK_ACCOUNT", "last4": "12", "name": "BOB"}""").status())
                .isEqualTo(400);
        assertThat(count("account")).isOne();
    }

    @Test
    void anEventUsesAnAccountCreatedByTheUser() {
        String bank = """
                {"bank": "HDFC", "instrument": "BANK_ACCOUNT", "last4": "5678", "name": "Salary"}""";
        long account = post(asha, "/api/accounts", bank).id();
        assertThat(post(asha, "/api/accounts", bank).status()).isEqualTo(409);
        store(debit("asha", "k1"));
        assertThat(count("account")).isOne();
        assertThat(ids("?accountId=" + account)).containsExactly(id("k1"));
    }

    @Test
    void showsTheBalanceOfAnAccount() {
        long account = post(asha, "/api/accounts", """
                {"bank": "BOB", "instrument": "BANK_ACCOUNT", "last4": "1111", "name": "BOB",
                 "openingBalance": "1000", "openingDate": "2026-12-01"}""").id();
        manual(account, "EXPENSE", "DEBIT", "300", "2026-12-02");
        manual(account, "INCOME", "CREDIT", "50", "2026-12-01");
        manual(account, "EXPENSE", "DEBIT", "999", "2026-11-30");
        long ignored = manual(account, "EXPENSE", "DEBIT", "5", "2026-12-03");
        assertThat(change(ignored, "\"status\": \"IGNORED\"").status()).isEqualTo(200);
        assertThat(balanceOf(account).asString()).isEqualTo("750.00");

        manual(account, "TRANSFER", "DEBIT", "100", "2026-12-04");
        manual(account, "INVESTMENT", "DEBIT", "50", "2026-12-04");
        assertThat(balanceOf(account).asString()).isEqualTo("600.00");

        Reply changed = patch(asha, "/api/accounts/" + account, "{\"openingBalance\": \"-10\"}");
        assertThat(changed.text("balance")).isEqualTo("-410.00");
        assertThat(changed.text("name")).isEqualTo("BOB");

        store(TestEvents.card(debit("asha", "card"), "1234", "PIXEL"));
        long card = jdbc.sql("select id from account where last4 = '1234'").query(Long.class).single();
        assertThat(balanceOf(card).isNull()).isTrue();
    }

    @Test
    void recordsInvestments() {
        store(debit("asha", "k1"));
        store(credit("asha", "k2"));
        assertThat(change(id("k1"), "\"kind\": \"INVESTMENT\"").text("kind")).isEqualTo("INVESTMENT");
        assertThat(change(id("k2"), "\"kind\": \"INVESTMENT\"").text("kind")).isEqualTo("INVESTMENT");
    }

    private long manual(long account, String kind, String direction, String amount, String date) {
        Reply reply = post(asha, "/api/transactions", """
                {"kind": "%s", "direction": "%s", "amount": "%s", "txnDate": "%s", "accountId": %d}"""
                .formatted(kind, direction, amount, date, account));
        assertThat(reply.status()).isEqualTo(201);
        return reply.id();
    }

    private JsonNode balanceOf(long account) {
        return get(asha, "/api/accounts").content().valueStream()
                .filter(node -> node.get("id").asLong() == account).findFirst().orElseThrow().get("balance");
    }

    private Reply change(long id, String fields) {
        return patch(asha, "/api/transactions/" + id, "{\"version\": 0, " + fields + "}");
    }

    private List<Long> ids(String query) {
        return get(asha, "/api/transactions" + query).content().valueStream().map(row -> row.get("id").asLong())
                .toList();
    }

    private long id(String dedupeKey) {
        return jdbc.sql("select id from txn where dedupe_key = ?").param(dedupeKey).query(Long.class).single();
    }

    private long category(String name) {
        return jdbc.sql("select id from category where user_id = ? and name = ?").params(asha.id(), name)
                .query(Long.class).single();
    }

    private void store(Object event) {
        TestEvents.store(importer, event);
    }
}
