package com.spendsense.ledger.ingest;

import com.spendsense.ledger.ingest.EventImporter.Position;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.concurrent.atomic.AtomicLong;

/** Events as the parser publishes them, with fake data. */
public final class TestEvents {

    public static final String TOPIC = "spendsense.transactions";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final AtomicLong OFFSET = new AtomicLong();

    private TestEvents() {
    }

    /** A UPI debit of 1234.10 from the account ending 5678 on 2026-12-05. */
    public static ObjectNode debit(String mailbox, String dedupeKey) {
        return parse("""
                {"schemaVersion": 1, "eventId": "00000000-0000-0000-0000-000000000001", "eventType": "TRANSACTION",
                 "dedupeKey": "%s", "processedAt": "2026-12-05T10:00:00Z",
                 "source": {"messageId": "<m@test>", "mailboxId": "%s", "filterId": "f", "from": "bank@example.test",
                            "subject": "s", "receivedAt": "2026-12-05T10:00:00Z", "matchedText": "Rs.1234.10 is debited"},
                 "parser": {"ruleId": "hdfc-upi-debit", "version": 1},
                 "account": {"bank": "HDFC", "instrument": "BANK_ACCOUNT", "last4": "5678", "cardProduct": null},
                 "transaction": {"type": "UPI_DEBIT", "direction": "DEBIT", "nature": "SPEND", "channel": "UPI",
                                 "amount": "1234.10", "currency": "INR", "transactionDate": "2026-12-05",
                                 "occurredAt": "2026-12-05T15:30:00+05:30", "timePrecision": "MINUTE",
                                 "referenceNo": "400000000001", "availableBalance": null},
                 "counterparty": {"name": "SAMPLE STORE", "vpa": "sample@okbank", "vpaMasked": false},
                 "statement": null, "tags": {}}""".formatted(dedupeKey, mailbox));
    }

    public static ObjectNode credit(String mailbox, String dedupeKey) {
        return nature(debit(mailbox, dedupeKey), "INCOME", "CREDIT");
    }

    public static ObjectNode nature(ObjectNode event, String nature, String direction) {
        set(event, "transaction.nature", nature);
        return set(event, "transaction.direction", direction);
    }

    /** A card event: refunds and spends carry digits, bill payments do not. */
    public static ObjectNode card(ObjectNode event, String last4, String product) {
        set(event, "account.instrument", "CREDIT_CARD");
        set(event, "account.last4", last4);
        return set(event, "account.cardProduct", product);
    }

    public static ObjectNode statement(String mailbox, String period) {
        return parse("""
                {"schemaVersion": 1, "eventType": "CARD_STATEMENT", "dedupeKey": "HDFC|STATEMENT|Pixel Play|%s",
                 "source": {"mailboxId": "%s", "matchedText": "Total Amount Due"},
                 "parser": {"ruleId": "hdfc-card-statement", "version": 1},
                 "account": {"bank": "HDFC", "instrument": "CREDIT_CARD", "last4": null, "cardProduct": "Pixel Play"},
                 "transaction": null, "counterparty": null,
                 "statement": {"period": "%s", "totalDue": "14847.95", "minimumDue": "789.46",
                               "dueDate": "2027-01-02"}, "tags": {}}""".formatted(period, mailbox, period));
    }

    /** Sets a field named like {@code transaction.amount}. */
    public static ObjectNode set(ObjectNode event, String path, String value) {
        int dot = path.indexOf('.');
        ObjectNode parent = dot < 0 ? event : (ObjectNode) event.get(path.substring(0, dot));
        parent.put(path.substring(dot + 1), value);
        return event;
    }

    public static void store(EventImporter importer, Object payload) {
        importer.importRecord(payload == null ? null : payload.toString(),
                new Position(TOPIC, 0, OFFSET.incrementAndGet()));
    }

    private static ObjectNode parse(String text) {
        return (ObjectNode) JSON.readTree(text);
    }
}
