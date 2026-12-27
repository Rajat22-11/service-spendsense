package com.spendsense.ledger.ingest;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface IngestionFailureRepository extends JpaRepository<IngestionFailure, Long> {

    /** A record that fails again replaces its earlier failure. */
    @Transactional
    @Modifying
    @Query(nativeQuery = true, value = """
            insert into ingestion_failure
                (reason, detail, mailbox_id, payload, topic, partition_no, record_offset, created_at)
            values (:reason, :detail, :mailboxId, :payload, :topic, :partition, :offset, now())
            on conflict (topic, partition_no, record_offset) do update
            set reason = excluded.reason, detail = excluded.detail, mailbox_id = excluded.mailbox_id,
                payload = excluded.payload""")
    void upsert(String reason, String detail, String mailboxId, String payload, String topic, int partition,
                long offset);
}
