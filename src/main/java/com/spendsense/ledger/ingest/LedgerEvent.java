package com.spendsense.ledger.ingest;

import com.spendsense.ledger.account.Instrument;
import com.spendsense.ledger.transaction.Channel;
import com.spendsense.ledger.transaction.Direction;
import com.spendsense.ledger.transaction.Kind;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/** The part of the parser's ParsedEvent that the ledger uses. */
record LedgerEvent(
        EventType eventType,
        String dedupeKey,
        Source source,
        Parser parser,
        Account account,
        Transaction transaction,
        Counterparty counterparty,
        Statement statement
) {
    private static final int SCHEMA_VERSION = 1;
    /** Fits NUMERIC(14,2). Postgres would round further decimals without an error. */
    private static final Pattern MONEY = Pattern.compile("-?\\d{1,12}(\\.\\d{1,2})?");
    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
            .build();

    enum EventType { TRANSACTION, CARD_STATEMENT }

    enum Nature {
        SPEND(Kind.EXPENSE), INCOME(Kind.INCOME), REFUND(Kind.REFUND), BILL_PAYMENT(Kind.TRANSFER), INFO(null);

        private final Kind kind;

        Nature(Kind kind) {
            this.kind = kind;
        }

        Kind kind() {
            return kind;
        }
    }

    record Source(String mailboxId, String matchedText) {
    }

    record Parser(String ruleId) {
    }

    record Account(String bank, Instrument instrument, String last4, String cardProduct) {
    }

    record Transaction(Direction direction, Nature nature, Channel channel, String amount, LocalDate transactionDate,
                       OffsetDateTime occurredAt, String referenceNo) {
    }

    record Counterparty(String name, String vpa) {
    }

    record Statement(String period, String totalDue, String minimumDue, LocalDate dueDate) {
    }

    /** Keeps names, VPAs and account digits out of logs. */
    @Override
    public String toString() {
        return "LedgerEvent[" + eventType + "]";
    }

    static LedgerEvent read(String payload) {
        JsonNode tree = tree(payload);
        // Before binding: a later version may have another shape.
        JsonNode version = tree.path("schemaVersion");
        if (!version.isInt()) {
            throw RejectedEventException.invalid("schemaVersion is missing or not a number");
        }
        if (version.intValue() != SCHEMA_VERSION) {
            throw RejectedEventException.invalid("schemaVersion is not supported");
        }
        LedgerEvent event;
        try {
            event = JSON.treeToValue(tree, LedgerEvent.class);
        } catch (DatabindException e) {
            throw RejectedEventException.invalid(field(e) + " has an unreadable value");
        }
        event.validate();
        return event;
    }

    /** The mailbox named by a payload in any state, or null. Lets a failure be deleted with its owner. */
    static String mailboxIdOf(String payload) {
        try {
            JsonNode mailbox = tree(payload).path("source").path("mailboxId");
            return mailbox.isString() ? mailbox.stringValue() : null;
        } catch (RejectedEventException e) {
            return null;
        }
    }

    static BigDecimal money(String value, String field) {
        require(value, field);
        if (!MONEY.matcher(value).matches()) {
            throw RejectedEventException.invalid(field + " is not a valid amount");
        }
        return new BigDecimal(value).setScale(2);
    }

    private static JsonNode tree(String payload) {
        if (payload == null) {
            throw RejectedEventException.invalid("record has no value");
        }
        JsonNode tree;
        try {
            tree = JSON.readTree(payload);
        } catch (JacksonException e) {
            throw RejectedEventException.invalid("not readable JSON");
        }
        if (!tree.isObject()) {
            throw RejectedEventException.invalid("not a JSON object");
        }
        return tree;
    }

    private void validate() {
        require(eventType, "eventType");
        require(dedupeKey, "dedupeKey");
        require(source, "source");
        require(source.mailboxId(), "source.mailboxId");
        require(account, "account");
        require(account.bank(), "account.bank");
        require(account.instrument(), "account.instrument");
        if (account.instrument() == Instrument.CASH) {
            throw RejectedEventException.invalid("account.instrument cannot be CASH");
        }
        switch (eventType) {
            case TRANSACTION -> validateTransaction();
            case CARD_STATEMENT -> validateStatement();
        }
    }

    private void validateTransaction() {
        require(transaction, "transaction");
        require(transaction.direction(), "transaction.direction");
        require(transaction.nature(), "transaction.nature");
        require(transaction.channel(), "transaction.channel");
        require(transaction.transactionDate(), "transaction.transactionDate");
        if (money(transaction.amount(), "transaction.amount").signum() <= 0) {
            throw RejectedEventException.invalid("transaction.amount is not above 0");
        }
        Kind kind = transaction.nature().kind();
        if (kind == null) {
            throw RejectedEventException.invalid("transaction.nature does not describe a transaction");
        }
        if (!kind.allows(transaction.direction())) {
            throw RejectedEventException.invalid("transaction.nature does not fit transaction.direction");
        }
    }

    private void validateStatement() {
        require(account.cardProduct(), "account.cardProduct");
        require(statement, "statement");
        require(statement.period(), "statement.period");
        require(statement.dueDate(), "statement.dueDate");
        money(statement.totalDue(), "statement.totalDue");
        money(statement.minimumDue(), "statement.minimumDue");
        try {
            YearMonth.parse(statement.period());
        } catch (DateTimeParseException e) {
            throw RejectedEventException.invalid("statement.period is not yyyy-MM");
        }
    }

    private static void require(Object value, String field) {
        if (value == null || value instanceof String text && text.isBlank()) {
            throw RejectedEventException.invalid(field + " is missing");
        }
    }

    private static String field(DatabindException e) {
        return e.getPath().stream()
                .map(JacksonException.Reference::getPropertyName)
                .filter(name -> name != null)
                .reduce((a, b) -> a + "." + b)
                .orElse("event");
    }
}
