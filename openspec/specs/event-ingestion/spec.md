# event-ingestion Specification

## Purpose

Defines how parsed bank events become ledger rows: who owns them, how replays are handled, when an event counts as consumed, and what happens to events that cannot be stored.

## Requirements

### Requirement: Consumer group and starting position
The system SHALL consume `spendsense.transactions` with group `spendsense-ledger`, from the earliest offset when the group is new.

#### Scenario: New group
- **WHEN** the group has no committed offset and events are already on the topic
- **THEN** the earliest retained event onward is processed

#### Scenario: Listener turned off
- **WHEN** `KAFKA_LISTENER_ENABLED` is false
- **THEN** the system starts and serves the API without connecting to Kafka

### Requirement: Commit after saving
The system SHALL commit an event's offset only after the event, or its failure, is saved.

#### Scenario: Stop before saving
- **WHEN** the system stops after reading an event and before saving it
- **THEN** the event is processed again after a restart

### Requirement: Owner from the mailbox
The system SHALL store an event for the user mapped to its `source.mailboxId`. Without a mapping it MUST save a failure with reason `UNKNOWN_MAILBOX` and MUST NOT use a default user.

#### Scenario: Mapped mailbox
- **WHEN** an event arrives for a mailbox mapped to user A
- **THEN** the row belongs to user A

#### Scenario: Unmapped mailbox
- **WHEN** an event arrives for a mailbox with no mapping
- **THEN** no row is created and a failure `UNKNOWN_MAILBOX` holds the payload and the mailbox id

### Requirement: Transaction events become rows
The system SHALL store a `TRANSACTION` event as one bank row with status `NEW`. The kind comes from `nature`: `SPEND` gives `EXPENSE`, `INCOME` gives `INCOME`, `REFUND` gives `REFUND`, `BILL_PAYMENT` gives `TRANSFER`.

#### Scenario: Each nature
- **WHEN** one event of each nature arrives
- **THEN** four rows exist with kinds `EXPENSE`, `INCOME`, `REFUND` and `TRANSFER`

#### Scenario: Exact amount
- **WHEN** an event has amount `"1234.10"`
- **THEN** the stored amount is exactly 1234.10

#### Scenario: No counterparty
- **WHEN** the event's `counterparty` is null
- **THEN** the row is stored with no counterparty name and no VPA

#### Scenario: Unknown extra field
- **WHEN** an event has a field that is not in the contract
- **THEN** the field is ignored and the event is stored

### Requirement: Statement events become statements
The system SHALL store a `CARD_STATEMENT` event only as a card statement.

#### Scenario: Statement
- **WHEN** a `CARD_STATEMENT` event arrives
- **THEN** one card statement exists and no transaction row is created

### Requirement: Replays change nothing
The system SHALL ignore an event whose `dedupeKey` is already stored for the same user, for transactions and for statements.

#### Scenario: Replay after edits
- **WHEN** a user has changed the category, note, kind and status of a row and the same event arrives again
- **THEN** there is still one row and the edits are unchanged

#### Scenario: Whole topic replayed
- **WHEN** every retained event is consumed a second time
- **THEN** no row, statement or account is added

#### Scenario: Same key for two users
- **WHEN** two users' mailboxes each deliver an event with the same `dedupeKey`
- **THEN** each user has one row

### Requirement: Invalid events are saved as failures
The system SHALL save an invalid event with its payload as a failure with reason `INVALID_EVENT`, then commit it. The detail names the problem and never quotes the value.

#### Scenario: Unreadable JSON
- **WHEN** a record is not readable JSON or has no value
- **THEN** a failure is saved and the next record is processed

#### Scenario: Newer schema
- **WHEN** `schemaVersion` is above 1
- **THEN** a failure is saved, even if other fields have changed shape

#### Scenario: Unknown enum value
- **WHEN** an enum field holds an unknown value, or a transaction has nature `INFO`
- **THEN** a failure is saved

#### Scenario: Bad amount
- **WHEN** the transaction amount is 0, negative, not a number, or has more than 2 decimals or 12 whole digits
- **THEN** a failure is saved

#### Scenario: Missing required field
- **WHEN** a required field such as `dedupeKey`, `source.mailboxId` or `transactionDate` is missing
- **THEN** a failure is saved

#### Scenario: Kind and direction disagree
- **WHEN** the nature and direction give a combination the ledger does not allow, such as `SPEND` with `CREDIT`
- **THEN** a failure is saved

### Requirement: Database outage loses nothing
While the database is unavailable the system SHALL NOT commit, and SHALL retry the event without limit, waiting from 1 second up to 60 seconds between attempts.

#### Scenario: Outage and recovery
- **WHEN** the database is unavailable for more than 3 attempts and then returns
- **THEN** the event is stored and no failure is saved for it

### Requirement: Other errors are limited
The system SHALL try an event 3 times when it fails with any other error, then save a failure with reason `UNEXPECTED_ERROR` and commit it.

#### Scenario: Event that always fails
- **WHEN** storing an event keeps failing for a reason other than the database being unavailable
- **THEN** a failure is saved after 3 attempts and the next event is processed

### Requirement: One failure per record
The system SHALL keep at most one failure for each topic, partition and offset.

#### Scenario: Same record fails again
- **WHEN** a record with a saved failure is consumed again and fails again
- **THEN** there is one failure for it, holding the latest reason

### Requirement: Admin handles failures
The system SHALL let an admin list, retry and dismiss saved failures. A successful retry removes the failure.

#### Scenario: Retry after mapping the mailbox
- **WHEN** an admin maps the missing mailbox and retries an `UNKNOWN_MAILBOX` failure
- **THEN** the event is stored for the mapped user and the failure is gone

#### Scenario: Retry of an event already stored
- **WHEN** the retried event's `dedupeKey` is already stored for the user
- **THEN** nothing is added and the failure is gone

#### Scenario: Retry fails again
- **WHEN** the event still cannot be stored
- **THEN** the response is 409 and the failure stays with the latest reason

#### Scenario: Dismiss
- **WHEN** an admin deletes a failure
- **THEN** it is gone and nothing is stored
