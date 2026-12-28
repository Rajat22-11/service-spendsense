package com.spendsense.ledger.ingest;

import com.spendsense.ledger.IntegrationTest;
import com.spendsense.ledger.ingest.EventImporter.Position;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Map;

import static com.spendsense.ledger.ingest.TestEvents.card;
import static com.spendsense.ledger.ingest.TestEvents.credit;
import static com.spendsense.ledger.ingest.TestEvents.debit;
import static com.spendsense.ledger.ingest.TestEvents.nature;
import static com.spendsense.ledger.ingest.TestEvents.set;
import static com.spendsense.ledger.ingest.TestEvents.statement;
import static org.assertj.core.api.Assertions.assertThat;

class EventImporterTest extends IntegrationTest {

    @Autowired
    private EventImporter importer;

    private TestUser asha;

    @BeforeEach
    void createUser() {
        asha = user("asha");
    }

    // --- transactions

    @Test
    void storesEveryFieldOfATransaction() {
        store(debit("asha", "k1"));

        Map<String, Object> row = jdbc.sql("""
                select t.*, a.name as account_name, occurred_at at time zone 'UTC' as utc
                from txn t join account a on a.id = t.account_id""").query().singleRow();
        assertThat(row).containsEntry("user_id", asha.id()).containsEntry("kind", "EXPENSE")
                .containsEntry("direction", "DEBIT").containsEntry("status", "NEW").containsEntry("source", "BANK")
                .containsEntry("channel", "UPI").containsEntry("counterparty_name", "SAMPLE STORE")
                .containsEntry("counterparty_vpa", "sample@okbank").containsEntry("reference_no", "400000000001")
                .containsEntry("dedupe_key", "k1").containsEntry("rule_id", "hdfc-upi-debit")
                .containsEntry("matched_text", "Rs.1234.10 is debited").containsEntry("account_name", "HDFC Account 5678");
        assertThat(row.get("amount")).hasToString("1234.10");
        assertThat(row.get("txn_date")).hasToString("2026-12-05");
        assertThat(row.get("utc")).hasToString("2026-12-05 10:00:00.0");
        assertThat(count("ingestion_failure")).isZero();
    }

    @ParameterizedTest
    @CsvSource({"SPEND,DEBIT,EXPENSE", "INCOME,CREDIT,INCOME", "REFUND,CREDIT,REFUND", "BILL_PAYMENT,CREDIT,TRANSFER"})
    void mapsEachNature(String nature, String direction, String kind) {
        store(nature(debit("asha", "k1"), nature, direction));
        assertThat(strings("select kind from txn")).containsExactly(kind);
    }

    @Test
    void acceptsAnUnknownFieldAndNoCounterparty() {
        ObjectNode event = debit("asha", "k1").put("addedLater", true);
        event.putNull("counterparty");
        store(event);
        assertThat(strings("select kind from txn where counterparty_name is null and counterparty_vpa is null"))
                .hasSize(1);
    }

    @Test
    void aDuplicateKeepsTheEdits() {
        store(debit("asha", "k1"));
        jdbc.sql("""
                update txn set note = 'mine', kind = 'TRANSFER', status = 'REVIEWED',
                category_id = (select min(id) from category)""").update();
        List<Map<String, Object>> before = jdbc.sql("select * from txn").query().listOfRows();

        store(debit("asha", "k1"));

        assertThat(jdbc.sql("select * from txn").query().listOfRows()).isEqualTo(before);
        assertThat(count("account")).isOne();
        assertThat(count("ingestion_failure")).isZero();
    }

    // --- failures

    @Test
    void savesAnUnknownMailboxAndUsesNoDefaultUser() {
        store(debit("nobody", "k1"));
        assertThat(count("txn")).isZero();
        assertThat(jdbc.sql("select reason, mailbox_id, payload from ingestion_failure").query().singleRow())
                .containsEntry("reason", "UNKNOWN_MAILBOX").containsEntry("mailbox_id", "nobody")
                .containsEntry("payload", debit("nobody", "k1").toString());
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "eventType,OTHER", "eventType,null", "dedupeKey,null", "dedupeKey,' '",
            "source.mailboxId,null", "account.bank,null", "account.instrument,null", "account.instrument,WALLET",
            "account.instrument,CASH",
            "transaction.direction,null", "transaction.direction,CREDIT", "transaction.nature,null",
            "transaction.nature,GIFT", "transaction.nature,INFO", "transaction.channel,null",
            "transaction.transactionDate,null", "transaction.transactionDate,2026-02-30",
            "transaction.amount,null", "transaction.amount,0", "transaction.amount,0.00", "transaction.amount,-5.00",
            "transaction.amount,abc", "transaction.amount,1.234", "transaction.amount,1234567890123.00",
            "transaction.amount,1e3"})
    void savesAnInvalidEventWithoutQuotingItsValue(String field, String value) {
        store(set(debit("asha", "k1"), field, value));

        assertThat(count("txn")).isZero();
        assertThat(count("account")).isZero();
        Map<String, Object> failure = jdbc.sql("select * from ingestion_failure").query().singleRow();
        assertThat(failure).containsEntry("reason", "INVALID_EVENT");
        assertThat((String) failure.get("detail")).startsWith(field.equals("transaction.direction") && value != null
                ? "transaction.nature" : field).doesNotContain(value == null ? "null" : "'" + value + "'");
        assertThat((String) failure.get("payload")).contains("SAMPLE STORE");
    }

    @Test
    void savesAnEventOfANewerSchemaWhateverItsShape() {
        store("{\"schemaVersion\": 2, \"eventType\": {\"name\": \"new\"}, \"source\": {\"mailboxId\": \"asha\"}}");
        store("{\"source\": {\"mailboxId\": \"asha\"}}");
        assertThat(strings("select detail || '/' || mailbox_id from ingestion_failure order by id")).containsExactly(
                "schemaVersion is not supported/asha", "schemaVersion is missing or not a number/asha");
    }

    @Test
    void savesMissingObjects() {
        for (String part : List.of("source", "account", "transaction")) {
            ObjectNode event = debit("asha", "k1");
            event.putNull(part);
            store(event);
        }
        assertThat(strings("select detail from ingestion_failure order by id"))
                .containsExactly("source is missing", "account is missing", "transaction is missing");
    }

    @Test
    void savesUnreadableRecords() {
        store("{\"schemaVersion\": not json");
        store("[]");
        store("");
        store(null);
        assertThat(strings("select reason from ingestion_failure")).containsOnly("INVALID_EVENT").hasSize(4);
        assertThat(jdbc.sql("select count(*) from ingestion_failure where payload is null").query(Long.class)
                .single()).isOne();
    }

    @Test
    void savesAPayloadWithNulCharacters() {
        store("not\0json");
        store("{\"schemaVersion\": 2, \"source\": {\"mailboxId\": \"a\\u0000b\"}}");
        assertThat(strings("select payload from ingestion_failure order by id").getFirst()).isEqualTo("notjson");
        assertThat(count("ingestion_failure")).isEqualTo(2);
    }

    @Test
    void keepsOneFailureForEachRecord() {
        Position position = new Position(TestEvents.TOPIC, 1, 42);
        importer.importRecord("broken", position);
        importer.importRecord(debit("nobody", "k1").toString(), position);
        assertThat(strings("select reason from ingestion_failure")).containsExactly("UNKNOWN_MAILBOX");
    }

    // --- accounts

    @Test
    void linksEventsWithTheSameDigitsToOneAccount() {
        store(debit("asha", "k1"));
        jdbc.sql("update account set name = 'Salary account'").update();
        store(credit("asha", "k2"));
        store(card(debit("asha", "k3"), "5678", "PIXEL"));

        assertThat(strings("select name from account order by id"))
                .containsExactly("Salary account", "HDFC PIXEL 5678");
        assertThat(strings("select a.name from txn t join account a on a.id = t.account_id order by t.id"))
                .containsExactly("Salary account", "Salary account", "HDFC PIXEL 5678");
    }

    @ParameterizedTest
    @CsvSource({"PIXEL,Pixel Play", "Pixel Play,pixel"})
    void matchesTheOnlyCardByAPrefixInEitherDirection(String stored, String received) {
        store(card(debit("asha", "k1"), "1234", stored));
        store(card(nature(debit("asha", "k2"), "BILL_PAYMENT", "CREDIT"), null, received));
        assertThat(jdbc.sql("select count(distinct account_id) from txn").query(Long.class).single()).isOne();
        assertThat(jdbc.sql("select count(account_id) from txn").query(Long.class).single()).isEqualTo(2);
    }

    @Test
    void leavesTheAccountEmptyWithoutOneMatch() {
        store(card(debit("asha", "k1"), "1234", "Regalia"));
        store(card(debit("asha", "k2"), null, "Pixel Play"));
        store(card(debit("asha", "k3"), null, null));
        store(card(debit("asha", "k4"), "1111", "PIXEL"));
        store(card(debit("asha", "k5"), "2222", "Pixel Play"));
        store(card(debit("asha", "k6"), null, "Pixel Play"));

        assertThat(strings("select dedupe_key from txn where account_id is null order by id"))
                .containsExactly("k2", "k3", "k6");
        assertThat(count("ingestion_failure")).isZero();
    }

    // --- statements

    @Test
    void storesAStatementOnceAndNoTransaction() {
        store(card(debit("asha", "k1"), "1234", "PIXEL"));
        store(statement("asha", "2026-11"));
        store(statement("asha", "2026-11"));

        assertThat(count("txn")).isOne();
        Map<String, Object> row = jdbc.sql("select * from card_statement").query().singleRow();
        assertThat(row).containsEntry("period", "2026-11").containsEntry("card_product", "Pixel Play");
        assertThat(row.get("total_due")).hasToString("14847.95");
        assertThat(row.get("minimum_due")).hasToString("789.46");
        assertThat(row.get("due_date")).hasToString("2027-01-02");
        assertThat(row.get("account_id")).isNotNull();
    }

    @Test
    void storesAStatementWithNothingToPay() {
        store(set(set(statement("asha", "2026-11"), "statement.totalDue", "0.00"), "statement.minimumDue", "0.00"));
        assertThat(count("card_statement")).isOne();
    }

    @ParameterizedTest
    @ValueSource(strings = {"statement.period", "statement.totalDue", "statement.minimumDue", "statement.dueDate",
            "account.cardProduct"})
    void savesAnIncompleteStatement(String field) {
        store(set(statement("asha", "2026-11"), field, null));
        assertThat(count("card_statement")).isZero();
        assertThat(strings("select detail from ingestion_failure")).containsExactly(field + " is missing");
    }

    // --- suggested category

    @Test
    void copiesTheCategoryOfTheLatestReviewedRowWithTheSameVpa() {
        reviewed(debit("asha", "k1"), "Groceries");
        reviewed(debit("asha", "k2"), "Shopping");
        store(set(debit("asha", "k3"), "counterparty.name", "ANOTHER NAME"));
        assertThat(categoryOf("k3")).containsExactly("Shopping");
        assertThat(strings("select status from txn where dedupe_key = 'k3'")).containsExactly("NEW");
    }

    @Test
    void fallsBackToTheName() {
        reviewed(debit("asha", "k1"), "Groceries");
        store(set(debit("asha", "k2"), "counterparty.vpa", "other@okbank"));
        store(set(debit("asha", "k3"), "counterparty.vpa", null));
        assertThat(categoryOf("k2")).containsExactly("Groceries");
        assertThat(categoryOf("k3")).containsExactly("Groceries");
    }

    @Test
    void neverMatchesAMaskedVpa() {
        reviewed(set(debit("asha", "k1"), "counterparty.vpa", "****0000@okbank"), "Groceries");
        store(set(set(debit("asha", "k2"), "counterparty.vpa", "****0000@okbank"), "counterparty.name", "OTHER"));
        assertThat(categoryOf("k2")).isEmpty();
    }

    @Test
    void copiesNothingFromUnreviewedOrForeignRows() {
        user("bela");
        reviewed(debit("bela", "k1"), "Groceries");
        store(debit("asha", "k2"));
        jdbc.sql("update txn set status = 'IGNORED', category_id = (select min(id) from category where user_id = ?) "
                + "where dedupe_key = 'k2'").param(asha.id()).update();
        store(debit("asha", "k3"));
        assertThat(categoryOf("k3")).isEmpty();
    }

    // --- retry

    @Test
    void retriesAFailureOnceItsMailboxIsMapped() {
        TestUser admin = admin("admin");
        store(debit("second", "k1"));
        Reply failures = get(admin, "/api/admin/ingestion-failures");
        long id = failures.content().get(0).get("id").asLong();
        assertThat(failures.content().get(0).get("reason").asString()).isEqualTo("UNKNOWN_MAILBOX");
        String retry = "/api/admin/ingestion-failures/" + id + "/retry";

        assertThat(post(admin, retry, null).status()).isEqualTo(409);
        assertThat(count("ingestion_failure")).isOne();

        post(admin, "/api/admin/mailboxes", "{\"userId\": " + asha.id() + ", \"mailboxId\": \"second\"}");
        assertThat(post(admin, retry, null).status()).isEqualTo(204);
        assertThat(strings("select dedupe_key from txn")).containsExactly("k1");
        assertThat(count("ingestion_failure")).isZero();
        assertThat(post(admin, retry, null).status()).isEqualTo(404);
    }

    @Test
    void retryingAStoredEventRemovesTheFailureOnly() {
        TestUser admin = admin("admin");
        store(debit("asha", "k1"));
        importer.saveFailure(debit("asha", "k1").toString(), new Position(TestEvents.TOPIC, 1, 7),
                FailureReason.UNEXPECTED_ERROR, "test");
        long id = jdbc.sql("select id from ingestion_failure").query(Long.class).single();
        assertThat(post(admin, "/api/admin/ingestion-failures/" + id + "/retry", null).status()).isEqualTo(204);
        assertThat(count("txn")).isOne();
        assertThat(count("ingestion_failure")).isZero();
    }

    @Test
    void aRetryThatFailsAgainKeepsTheLatestReason() {
        TestUser admin = admin("admin");
        importer.saveFailure(set(debit("asha", "k1"), "source.matchedText", "a\0b").toString(),
                new Position(TestEvents.TOPIC, 1, 8), FailureReason.UNKNOWN_MAILBOX, "test");
        long id = jdbc.sql("select id from ingestion_failure").query(Long.class).single();
        assertThat(post(admin, "/api/admin/ingestion-failures/" + id + "/retry", null).status()).isEqualTo(409);
        assertThat(strings("select reason from ingestion_failure")).containsExactly("UNEXPECTED_ERROR");
    }

    @Test
    void dismissesAFailure() {
        TestUser admin = admin("admin");
        store("broken");
        long id = jdbc.sql("select id from ingestion_failure").query(Long.class).single();
        assertThat(delete(admin, "/api/admin/ingestion-failures/" + id).status()).isEqualTo(204);
        assertThat(count("ingestion_failure")).isZero();
        assertThat(delete(admin, "/api/admin/ingestion-failures/" + id).status()).isEqualTo(404);
    }

    private void reviewed(ObjectNode event, String category) {
        store(event);
        jdbc.sql("""
                update txn t set status = 'REVIEWED', category_id =
                (select id from category c where c.user_id = t.user_id and c.name = ?) where dedupe_key = ?""")
                .params(category, event.get("dedupeKey").stringValue()).update();
    }

    private List<String> categoryOf(String dedupeKey) {
        return jdbc.sql("select c.name from txn t join category c on c.id = t.category_id where dedupe_key = ?")
                .param(dedupeKey).query(String.class).list();
    }

    private List<String> strings(String sql) {
        return jdbc.sql(sql).query(String.class).list();
    }

    private void store(Object payload) {
        TestEvents.store(importer, payload);
    }
}
