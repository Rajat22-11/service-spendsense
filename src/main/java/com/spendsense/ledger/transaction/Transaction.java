package com.spendsense.ledger.transaction;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "txn")
@Getter
public class Transaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long userId;
    private Long accountId;
    private Long categoryId;
    @Enumerated(EnumType.STRING)
    private Kind kind;
    @Enumerated(EnumType.STRING)
    private Direction direction;
    @Enumerated(EnumType.STRING)
    private Status status;
    @Enumerated(EnumType.STRING)
    private Source source;
    private BigDecimal amount;
    private LocalDate txnDate;
    private Instant occurredAt;
    @Enumerated(EnumType.STRING)
    private Channel channel;
    private String counterpartyName;
    private String counterpartyVpa;
    private String referenceNo;
    private String note;
    private String dedupeKey;
    private String ruleId;
    private String matchedText;
    @Version
    private long version;
    private Instant createdAt;
    private Instant updatedAt;

    protected Transaction() {
    }

    Transaction(Long userId, BankTransaction bank) {
        this.userId = userId;
        this.source = Source.BANK;
        this.status = Status.NEW;
        this.dedupeKey = bank.dedupeKey();
        this.accountId = bank.accountId();
        this.kind = bank.kind();
        this.direction = bank.direction();
        this.channel = bank.channel();
        this.amount = bank.amount();
        this.txnDate = bank.txnDate();
        this.occurredAt = bank.occurredAt();
        this.counterpartyName = bank.counterpartyName();
        this.counterpartyVpa = bank.counterpartyVpa();
        this.referenceNo = bank.referenceNo();
        this.ruleId = bank.ruleId();
        this.matchedText = bank.matchedText();
    }

    /** A row the user enters. It needs no review. */
    Transaction(Long userId, NewTransaction entry) {
        this.userId = userId;
        this.source = Source.MANUAL;
        this.status = Status.REVIEWED;
        this.accountId = entry.accountId();
        this.categoryId = entry.categoryId();
        this.kind = entry.kind();
        this.direction = entry.direction();
        this.amount = entry.amount();
        this.txnDate = entry.txnDate();
        this.counterpartyName = entry.counterpartyName();
        this.counterpartyVpa = entry.counterpartyVpa();
        this.referenceNo = entry.referenceNo();
        this.note = entry.note();
    }

    /** A row from the user's earlier records. It needs no review. */
    Transaction(Long userId, ImportRow row) {
        this.userId = userId;
        this.source = Source.IMPORT;
        this.status = Status.REVIEWED;
        this.dedupeKey = row.dedupeKey();
        this.accountId = row.accountId();
        this.categoryId = row.categoryId();
        this.kind = row.kind();
        this.direction = row.direction();
        this.amount = row.amount();
        this.txnDate = row.txnDate();
        this.counterpartyName = row.counterpartyName();
        this.note = row.note();
    }

    /** Applies what the change mentions. The rules are checked by {@link TransactionService}. */
    void apply(TransactionChange change) {
        kind = or(change.kind(), kind);
        status = or(change.status(), status);
        categoryId = or(change.categoryId(), categoryId);
        note = change.note() == null ? note : change.note().isBlank() ? null : change.note();
        amount = or(change.amount(), amount);
        direction = or(change.direction(), direction);
        txnDate = or(change.txnDate(), txnDate);
        accountId = or(change.accountId(), accountId);
        counterpartyName = or(change.counterpartyName(), counterpartyName);
        counterpartyVpa = or(change.counterpartyVpa(), counterpartyVpa);
        referenceNo = or(change.referenceNo(), referenceNo);
    }

    public void markReviewed() {
        status = Status.REVIEWED;
    }

    private static <T> T or(T changed, T current) {
        return changed != null ? changed : current;
    }

    void setCategoryId(Long categoryId) {
        this.categoryId = categoryId;
    }

    @PrePersist
    void created() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void updated() {
        updatedAt = Instant.now();
    }
}
