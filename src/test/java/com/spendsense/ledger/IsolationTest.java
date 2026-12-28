package com.spendsense.ledger;

import com.spendsense.ledger.ingest.EventImporter;
import com.spendsense.ledger.ingest.TestEvents;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpMethod;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Two users with the same kind of data never see or change each other's. */
class IsolationTest extends IntegrationTest {

    @Autowired
    private EventImporter importer;

    private TestUser asha;
    private TestUser bela;

    @BeforeEach
    void createUsers() {
        asha = user("asha");
        bela = user("bela");
    }

    @Test
    void theSameEventIsStoredOnceForEachUser() {
        for (int i = 0; i < 2; i++) {
            TestEvents.store(importer, TestEvents.debit("asha", "same-key"));
            TestEvents.store(importer, TestEvents.debit("bela", "same-key"));
            TestEvents.store(importer, TestEvents.statement("asha", "2026-11"));
            TestEvents.store(importer, TestEvents.statement("bela", "2026-11"));
        }
        for (String table : new String[]{"txn", "account", "card_statement"}) {
            assertThat(jdbc.sql("select user_id from " + table + " order by user_id").query(Long.class).list())
                    .as(table).containsExactly(asha.id(), bela.id());
        }
    }

    @Test
    void everyIdOfAnotherUserIsNotFound() {
        Ids a = populate(asha, "asha");
        Ids b = populate(bela, "bela");
        List<Object> before = everything();

        // In the path.
        same404(HttpMethod.GET, "/api/transactions/%s", a.debit(), null);
        same404(HttpMethod.PATCH, "/api/transactions/%s", a.manual(), "{\"version\": 0, \"note\": \"x\"}");
        same404(HttpMethod.DELETE, "/api/transactions/%s", a.manual(), null);
        same404(HttpMethod.PUT, "/api/transactions/%s/splits", a.debit(), "[]");
        same404(HttpMethod.PATCH, "/api/friends/%s", a.friend(), "{\"name\": \"x\"}");
        same404(HttpMethod.GET, "/api/friends/%s/history", a.friend(), null);
        same404(HttpMethod.DELETE, "/api/settlements/%s", a.settlement(), null);
        same404(HttpMethod.PATCH, "/api/accounts/%s", a.account(), "{\"name\": \"x\"}");
        same404(HttpMethod.PATCH, "/api/categories/%s", a.category(), "{\"name\": \"x\"}");

        // In the body.
        String cash = "{\"kind\": \"EXPENSE\", \"direction\": \"DEBIT\", \"amount\": \"5\", \"txnDate\": \"2026-12-05\"";
        assertThat(post(bela, "/api/transactions", cash + ", \"accountId\": " + a.account() + "}").status())
                .isEqualTo(404);
        assertThat(post(bela, "/api/transactions", cash + ", \"categoryId\": " + a.category() + "}").status())
                .isEqualTo(404);
        String manual = "/api/transactions/" + b.manual();
        assertThat(patch(bela, manual, "{\"version\": 0, \"accountId\": " + a.account() + "}").status()).isEqualTo(404);
        assertThat(patch(bela, manual, "{\"version\": 0, \"categoryId\": " + a.category() + "}").status())
                .isEqualTo(404);
        assertThat(put(bela, "/api/transactions/" + b.debit() + "/splits",
                "[{\"friendId\": " + a.friend() + ", \"amount\": \"1\"}]").status()).isEqualTo(404);
        String repayment = "{\"amount\": \"1\", \"settledOn\": \"2026-12-06\", \"friendId\": ";
        assertThat(post(bela, "/api/settlements", repayment + a.friend() + "}").status()).isEqualTo(404);
        assertThat(post(bela, "/api/settlements", repayment + b.friend() + ", \"txnId\": " + a.credit() + "}")
                .status()).isEqualTo(404);

        String row = "{\"rows\": [{\"importKey\": \"1\", \"kind\": \"EXPENSE\", \"direction\": \"DEBIT\", "
                + "\"amount\": \"5\", \"txnDate\": \"2026-12-05\", ";
        assertThat(post(bela, "/api/transactions/import", row + "\"accountId\": " + a.account() + "}]}").status())
                .isEqualTo(404);
        assertThat(post(bela, "/api/transactions/import", row + "\"categoryId\": " + a.category() + "}]}").status())
                .isEqualTo(404);

        assertThat(everything()).isEqualTo(before);
    }

    @Test
    void anotherUsersRowsNeverMatchOrCount() {
        TestEvents.store(importer, TestEvents.debit("asha", "d"));
        String body = "{\"rows\": [{\"importKey\": \"1\", \"kind\": \"EXPENSE\", \"direction\": \"DEBIT\", "
                + "\"amount\": \"1234.10\", \"txnDate\": \"2026-12-05\"}]}";
        Reply reply = post(bela, "/api/transactions/import", body);
        assertThat(reply.body().get("imported").asInt()).isOne();
        assertThat(reply.body().get("unmatchedBankTransactionIds")).isEmpty();
        // The same key is free for another user.
        assertThat(post(asha, "/api/transactions/import", body.replace("1234.10", "7")).body().get("imported")
                .asInt()).isOne();
        String bank = "{\"bank\": \"BOB\", \"instrument\": \"BANK_ACCOUNT\", \"last4\": \"1111\", \"name\": \"BOB\"}";
        long account = post(asha, "/api/accounts", bank).id();
        assertThat(post(bela, "/api/accounts", bank).text("balance")).isEqualTo("0.00");
        assertThat(patch(bela, "/api/accounts/" + account, "{\"openingBalance\": \"9\"}").status()).isEqualTo(404);
    }

    @Test
    void listsAndSummaryHoldOnlyTheOwnData() {
        populate(asha, "asha");
        for (String path : List.of("/api/transactions", "/api/friends", "/api/accounts", "/api/statements")) {
            assertThat(get(asha, path).content()).as(path).isNotEmpty();
            assertThat(get(bela, path).content()).as(path).isEmpty();
        }
        assertThat(get(bela, "/api/categories?size=100").content()).hasSize(21);

        Reply summary = get(bela, "/api/summary?month=2026-12");
        for (String field : List.of("spent", "refunds", "netSpend", "income", "friendsOwe")) {
            assertThat(summary.text(field)).as(field).isEqualTo("0.00");
        }
        assertThat(summary.body().get("newCount").asInt()).isZero();
        assertThat(get(asha, "/api/summary?month=2026-12").text("spent")).isNotEqualTo("0.00");
    }

    @Test
    void theDatabaseItselfRejectsMixedOwners() {
        Ids a = populate(asha, "asha");
        Ids b = populate(bela, "bela");
        for (String sql : List.of(
                "update txn set account_id = " + a.account() + " where id = " + b.debit(),
                "update txn set category_id = " + a.category() + " where id = " + b.debit(),
                "update split set friend_id = " + a.friend() + " where user_id = " + bela.id(),
                "update settlement set txn_id = " + a.credit() + " where user_id = " + bela.id())) {
            assertThatThrownBy(() -> jdbc.sql(sql).update()).as(sql)
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    private record Ids(long debit, long credit, long manual, long account, long category, long friend,
                       long settlement) {
    }

    private Ids populate(TestUser user, String mailbox) {
        TestEvents.store(importer, TestEvents.debit(mailbox, "d"));
        TestEvents.store(importer, TestEvents.credit(mailbox, "c"));
        TestEvents.store(importer, TestEvents.statement(mailbox, "2026-11"));
        long credit = get(user, "/api/transactions?kind=INCOME").content().get(0).get("id").asLong();
        long debit = get(user, "/api/transactions?kind=EXPENSE").content().get(0).get("id").asLong();
        long manual = post(user, "/api/transactions", "{\"kind\": \"EXPENSE\", \"direction\": \"DEBIT\", "
                + "\"amount\": \"5\", \"txnDate\": \"2026-12-05\"}").id();
        long friend = post(user, "/api/friends", "{\"name\": \"Ravi\"}").id();
        put(user, "/api/transactions/" + debit + "/splits",
                "[{\"friendId\": " + friend + ", \"amount\": \"10.00\"}]");
        long settlement = post(user, "/api/settlements", "{\"friendId\": " + friend + ", \"txnId\": " + credit
                + ", \"amount\": \"5\", \"settledOn\": \"2026-12-06\"}").id();
        return new Ids(debit, credit, manual, get(user, "/api/accounts").content().get(0).get("id").asLong(),
                get(user, "/api/categories").content().get(0).get("id").asLong(), friend, settlement);
    }

    /** The answer must not tell another user's id from one that does not exist. */
    private void same404(HttpMethod method, String path, long foreignId, String body) {
        Reply foreign = call(bela, method, path.formatted(foreignId), body);
        Reply missing = call(bela, method, path.formatted(999999), body);
        assertThat(foreign.status()).as(method + " " + path).isEqualTo(404);
        assertThat(missing.status()).isEqualTo(404);
        assertThat(foreign.text("detail")).isEqualTo(missing.text("detail"));
        assertThat(foreign.text("code")).isEqualTo(missing.text("code")).isEqualTo("NOT_FOUND");
        assertThat(foreign.text("title")).isEqualTo(missing.text("title"));
    }

    private List<Object> everything() {
        return Stream.of("txn", "account", "category", "friend", "split", "settlement")
                .<Object>map(table -> jdbc.sql("select * from " + table + " order by id").query().listOfRows())
                .toList();
    }
}
