# Event ingestion

The ledger consumes `spendsense.transactions` with group `spendsense-ledger`. A new group starts at the earliest offset.

## Flow

```mermaid
flowchart TD
    rec(["record"]) --> read["read JSON, check schemaVersion, bind, validate"]
    read -->|invalid| inv["save INVALID_EVENT"]
    read --> owner{"mailbox mapped to a user?"}
    owner -->|no| unk["save UNKNOWN_MAILBOX"]
    owner -->|yes| dup{"dedupeKey already stored for this user?"}
    dup -->|yes| skip(["DUPLICATE: nothing changes"])
    dup -->|no| acc["resolve account"]
    acc --> type{"eventType"}
    type -->|TRANSACTION| cat["suggest category, insert txn as NEW"]
    type -->|CARD_STATEMENT| st["insert card_statement"]
    cat & st & skip & inv & unk --> commit(["commit offset"])
```

The lookup, account creation and insert run in one database transaction. A failure is saved in its own transaction.

There is never a fallback to a default user. An event whose mailbox is not mapped is kept as a failure until an admin maps
it and retries.

## Validation

See [what the ledger reads](04-message-contracts.md#what-the-ledger-reads). The `detail` of a failure names the field and
the problem, never the value, for example `transaction.amount is not above 0`.

## Duplicates

The key is `(user_id, dedupeKey)`. A repeat is logged as `DUPLICATE` and changes nothing, so a replay never overwrites
the user's category, note, kind or status. Two users can each store the same key.

If two threads insert the same key at once, the unique constraint rejects one. Its retry finds the row and ends as a
duplicate.

## Retries

| Error | Attempts | Backoff | Then |
|---|---|---|---|
| Invalid event, unknown mailbox | 1 | none | saved as failure, committed |
| Database unavailable | unlimited | 1 s doubling to 60 s | stored when the database returns |
| Any other exception | 3 | 1 s, 2 s | saved as `UNEXPECTED_ERROR` with the exception type |

"Database unavailable" means a connection or transient data error, or SQLState class `08`, `53` or `57`
(`common/DatabaseErrors`). While it lasts, that partition waits: order is kept and nothing is lost, as long as the outage
is shorter than the topic's retention. If saving an `UNEXPECTED_ERROR` failure itself fails, the offset is not committed
and the record comes back.

## Failures

Each failure keeps the raw payload and its Kafka position. NUL characters are removed first, because Postgres cannot store
them and the partition would block.

Admins list, retry and dismiss failures through the [admin API](api/admin.md#ingestion-failures).

- A successful retry stores the event and removes the failure.
- A retry that is rejected again updates the failure and answers `409 EVENT_STILL_REJECTED`.
- A failure with no readable `mailboxId` cannot be tied to a user. It is not removed when a user is deleted and has to be
  dismissed by hand.

## Consumer settings

| Setting | Value |
|---|---|
| Deserializers | string key and value |
| `enable-auto-commit` | `false` |
| `ack-mode` | `record` |
| `concurrency` | 2 |
| `max-poll-records` | 50 |
| `KAFKA_LISTENER_ENABLED=false` | serves the API without consuming |
