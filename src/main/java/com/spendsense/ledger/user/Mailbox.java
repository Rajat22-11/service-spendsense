package com.spendsense.ledger.user;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.Getter;

/** Says whose events arrive from a fetcher mailbox. */
@Entity
@Getter
public class Mailbox {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long userId;
    private String mailboxId;

    protected Mailbox() {
    }

    Mailbox(Long userId, String mailboxId) {
        this.userId = userId;
        this.mailboxId = mailboxId;
    }
}
