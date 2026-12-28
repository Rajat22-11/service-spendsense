package com.spendsense.ledger.ingest;

import com.spendsense.ledger.account.AccountService;
import com.spendsense.ledger.common.ApiException;
import com.spendsense.ledger.common.ErrorCode;
import com.spendsense.ledger.statement.CardStatement;
import com.spendsense.ledger.statement.CardStatementRepository;
import com.spendsense.ledger.transaction.BankTransaction;
import com.spendsense.ledger.transaction.TransactionService;
import com.spendsense.ledger.user.Mailbox;
import com.spendsense.ledger.user.MailboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Turns the payload of an event into a ledger row, or into a saved failure. */
@Service
public class EventImporter {

    private static final Logger log = LoggerFactory.getLogger(EventImporter.class);

    /** Where a record sits on Kafka. */
    record Position(String topic, int partition, long offset) {
    }

    private final MailboxRepository mailboxes;
    private final AccountService accounts;
    private final TransactionService transactions;
    private final CardStatementRepository statements;
    private final IngestionFailureRepository failures;
    private final TransactionTemplate transaction;

    public EventImporter(MailboxRepository mailboxes, AccountService accounts, TransactionService transactions,
                         CardStatementRepository statements, IngestionFailureRepository failures,
                         TransactionTemplate transaction) {
        this.mailboxes = mailboxes;
        this.accounts = accounts;
        this.transactions = transactions;
        this.statements = statements;
        this.failures = failures;
        this.transaction = transaction;
    }

    /** Returns once the event or its failure is saved. Any exception means that neither is. */
    void importRecord(String payload, Position position) {
        try {
            store(payload, position);
        } catch (RejectedEventException e) {
            saveFailure(payload, position, e.reason(), e.getMessage());
        }
    }

    /** Tries a saved failure again and removes it once its event is stored. */
    void retry(Long id) {
        IngestionFailure failure = failures.findById(id).orElseThrow(ApiException::notFound);
        Position position = new Position(failure.getTopic(), failure.getPartitionNo(), failure.getRecordOffset());
        try {
            store(failure.getPayload(), position);
        } catch (RejectedEventException e) {
            saveFailure(failure.getPayload(), position, e.reason(), e.getMessage());
            throw new ApiException(ErrorCode.EVENT_STILL_REJECTED, "Still not stored: " + e.getMessage());
        } catch (RuntimeException e) {
            // Fails as well if the database is unavailable, which leaves the failure as it was.
            saveFailure(failure.getPayload(), position, FailureReason.UNEXPECTED_ERROR,
                    e.getClass().getSimpleName());
            throw new ApiException(ErrorCode.EVENT_STILL_REJECTED, "Still not stored: unexpected error");
        }
        failures.deleteById(id);
    }

    void saveFailure(String payload, Position position, FailureReason reason, String detail) {
        failures.upsert(reason.name(), detail, withoutNul(LedgerEvent.mailboxIdOf(payload)), withoutNul(payload),
                position.topic(), position.partition(), position.offset());
        log.warn("event not stored topic={} partition={} offset={} reason={}", position.topic(),
                position.partition(), position.offset(), reason);
    }

    /** Stores the event unless its owner already has it. */
    private void store(String payload, Position position) {
        LedgerEvent event = LedgerEvent.read(payload);
        Boolean stored = transaction.execute(status -> {
            Long userId = mailboxes.findByMailboxId(event.source().mailboxId())
                    .map(Mailbox::getUserId)
                    .orElseThrow(() -> new RejectedEventException(FailureReason.UNKNOWN_MAILBOX,
                            "source.mailboxId is not mapped to a user"));
            return switch (event.eventType()) {
                case TRANSACTION -> storeTransaction(userId, event);
                case CARD_STATEMENT -> storeStatement(userId, event);
            };
        });
        log.info("event outcome={} type={} topic={} partition={} offset={}",
                Boolean.TRUE.equals(stored) ? "STORED" : "DUPLICATE", event.eventType(), position.topic(),
                position.partition(), position.offset());
    }

    private boolean storeTransaction(Long userId, LedgerEvent event) {
        if (transactions.isStored(userId, event.dedupeKey())) {
            return false;
        }
        LedgerEvent.Transaction txn = event.transaction();
        LedgerEvent.Counterparty counterparty = event.counterparty();
        transactions.storeBankRow(userId, new BankTransaction(
                event.dedupeKey(),
                accountOf(userId, event),
                txn.nature().kind(),
                txn.direction(),
                txn.channel(),
                LedgerEvent.money(txn.amount(), "transaction.amount"),
                txn.transactionDate(),
                txn.occurredAt() == null ? null : txn.occurredAt().toInstant(),
                counterparty == null ? null : counterparty.name(),
                counterparty == null ? null : counterparty.vpa(),
                txn.referenceNo(),
                event.parser() == null ? null : event.parser().ruleId(),
                event.source().matchedText()));
        return true;
    }

    private boolean storeStatement(Long userId, LedgerEvent event) {
        if (statements.existsByUserIdAndDedupeKey(userId, event.dedupeKey())) {
            return false;
        }
        LedgerEvent.Statement statement = event.statement();
        statements.save(new CardStatement(userId, event.dedupeKey(), accountOf(userId, event),
                event.account().cardProduct(), statement.period(),
                LedgerEvent.money(statement.totalDue(), "statement.totalDue"),
                LedgerEvent.money(statement.minimumDue(), "statement.minimumDue"), statement.dueDate()));
        return true;
    }

    private Long accountOf(Long userId, LedgerEvent event) {
        LedgerEvent.Account account = event.account();
        return accounts.resolve(userId, account.bank(), account.instrument(), account.last4(),
                account.cardProduct());
    }

    /** Postgres cannot store NUL. Keeping it would make the failure impossible to save and block the partition. */
    private static String withoutNul(String value) {
        return value == null ? null : value.replace("\0", "");
    }
}
