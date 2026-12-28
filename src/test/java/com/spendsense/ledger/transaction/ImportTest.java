package com.spendsense.ledger.transaction;

import com.spendsense.ledger.IntegrationTest;
import com.spendsense.ledger.ingest.EventImporter;
import com.spendsense.ledger.ingest.TestEvents;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

import java.util.Arrays;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class ImportTest extends IntegrationTest {

    @Autowired
    private EventImporter importer;

    private TestUser asha;

    @BeforeEach
    void createUser() {
        asha = user("asha");
    }

    @Test
    void storesReviewedRows() {
        Reply reply = run(false, row("a", "10"), row("b", "20"), row("c", "30"));
        assertThat(reply.status()).isEqualTo(200);
        assertCounts(reply, 3, 0, 0);
        assertThat(outcomes(reply)).isEqualTo("IMPORTED IMPORTED IMPORTED");
        Reply stored = get(asha, "/api/transactions/" + reply.body().get("rows").get(0).get("transactionId").asLong());
        assertThat(stored.text("source")).isEqualTo("IMPORT");
        assertThat(stored.text("status")).isEqualTo("REVIEWED");
        assertThat(stored.text("counterpartyName")).isEqualTo("Tea stall");
        assertThat(stored.text("note")).isEqualTo("with lunch");
    }

    @Test
    void importingAgainAddsNothingAndKeepsEdits() {
        run(false, row("a", "10"), row("b", "20"));
        long id = jdbc.sql("select id from txn where dedupe_key = 'import:a'").query(Long.class).single();
        assertThat(patch(asha, "/api/transactions/" + id, "{\"version\": 0, \"amount\": \"11\"}").text("source"))
                .isEqualTo("IMPORT");

        Reply again = run(false, row("a", "10"), row("b", "20"));
        assertCounts(again, 0, 2, 0);
        assertThat(again.body().get("rows").get(0).get("transactionId").asLong()).isEqualTo(id);
        assertThat(count("txn")).isEqualTo(2);
        assertThat(get(asha, "/api/transactions/" + id).text("amount")).isEqualTo("11.00");

        assertThat(delete(asha, "/api/transactions/" + id).status()).isEqualTo(204);
        assertCounts(run(false, row("a", "10"), row("b", "20")), 1, 1, 0);
    }

    @Test
    void oneInvalidRowStoresNothing() {
        Reply zero = run(false, row("a", "10"), row("b", "0"));
        assertThat(zero.status()).isEqualTo(400);
        assertThat(zero.body().get("errors").has("rows[1].amount")).isTrue();

        Reply kind = run(false, row("a", "10"), row("b", "20").replace("\"DEBIT\"", "\"CREDIT\""));
        assertThat(kind.text("code")).isEqualTo("KIND_DIRECTION_MISMATCH");
        assertThat(kind.body().get("errors").has("rows[1].kind")).isTrue();

        Reply repeated = run(false, row("a", "10"), row("a", "20"));
        assertThat(repeated.status()).isEqualTo(400);
        assertThat(repeated.body().get("errors").has("rows[1].importKey")).isTrue();

        Reply foreign = run(false, row("a", "10"), row("b", "20").replace("}", ", \"accountId\": 999}"));
        assertThat(foreign.status()).isEqualTo(404);
        assertThat(count("txn")).isZero();
    }

    @Test
    void takesAtMost5000Rows() {
        String[] rows = IntStream.range(0, 5001).mapToObj(i -> row("k" + i, "1")).toArray(String[]::new);
        assertThat(run(true, rows).status()).isEqualTo(400);
        assertCounts(run(true, Arrays.copyOf(rows, 5000)), 5000, 0, 0);
    }

    @Test
    void skipsWhatTheBankReportedOnce() {
        TestEvents.store(importer, TestEvents.debit("asha", "bank"));
        TestEvents.store(importer, TestEvents.credit("asha", "other"));
        long bank = jdbc.sql("select id from txn where dedupe_key = 'bank'").query(Long.class).single();
        long other = jdbc.sql("select id from txn where dedupe_key = 'other'").query(Long.class).single();

        for (int run = 0; run < 2; run++) {
            Reply reply = run(false, row("a", "1234.1"), row("b", "1234.10"));
            assertThat(reply.body().get("matchedBankRow").asInt()).isOne();
            assertThat(reply.body().get("rows").get(0).get("outcome").asString()).isEqualTo("MATCHED_BANK_ROW");
            assertThat(reply.body().get("rows").get(0).get("transactionId").asLong()).isEqualTo(bank);
            assertThat(reply.body().get("unmatchedBankTransactionIds").valueStream().map(JsonNode::asLong))
                    .containsExactly(other);
            assertThat(count("txn")).isEqualTo(3);
        }
        assertThat(jdbc.sql("select version from txn where id = ?").param(bank).query(Long.class).single()).isZero();
    }

    @Test
    void aDryRunStoresNothing() {
        Reply reply = run(true, row("a", "10"));
        assertCounts(reply, 1, 0, 0);
        assertThat(reply.body().get("rows").get(0).get("transactionId").isNull()).isTrue();
        assertThat(count("txn")).isZero();
    }

    private static String row(String key, String amount) {
        return """
                {"importKey": "%s", "kind": "EXPENSE", "direction": "DEBIT", "amount": "%s",
                 "txnDate": "2026-12-05", "counterpartyName": "Tea stall", "note": "with lunch"}"""
                .formatted(key, amount);
    }

    private Reply run(boolean dryRun, String... rows) {
        return post(asha, "/api/transactions/import", "{\"dryRun\": " + dryRun + ", \"rows\": ["
                + String.join(",", rows) + "]}");
    }

    private static String outcomes(Reply reply) {
        return reply.body().get("rows").valueStream().map(row -> row.get("outcome").asString())
                .collect(Collectors.joining(" "));
    }

    private static void assertCounts(Reply reply, int imported, int already, int matched) {
        assertThat(reply.body().get("imported").asInt()).isEqualTo(imported);
        assertThat(reply.body().get("alreadyImported").asInt()).isEqualTo(already);
        assertThat(reply.body().get("matchedBankRow").asInt()).isEqualTo(matched);
    }
}
