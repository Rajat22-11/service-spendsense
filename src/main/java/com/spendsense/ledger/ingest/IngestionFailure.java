package com.spendsense.ledger.ingest;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.Getter;

import java.time.Instant;

/** An event that could not be stored. Rows are written by {@link IngestionFailureRepository#upsert}. */
@Entity
@Getter
public class IngestionFailure {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Enumerated(EnumType.STRING)
    private FailureReason reason;
    private String detail;
    private String mailboxId;
    private String payload;
    private String topic;
    private int partitionNo;
    private long recordOffset;
    private Instant createdAt;

    protected IngestionFailure() {
    }
}
