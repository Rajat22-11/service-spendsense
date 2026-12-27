package com.spendsense.ledger.user;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface MailboxRepository extends JpaRepository<Mailbox, Long> {

    Optional<Mailbox> findByMailboxId(String mailboxId);

    /** Native, so that this package does not depend on the ingest package. */
    @Modifying
    @Query(nativeQuery = true, value = """
            delete from ingestion_failure
            where mailbox_id in (select m.mailbox_id from mailbox m where m.user_id = :userId)""")
    void deleteFailuresOfUser(Long userId);
}
