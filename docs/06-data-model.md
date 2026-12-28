# Data model

The schema is two Flyway migrations, [`V1__schema.sql`](../src/main/resources/db/migration/V1__schema.sql) and
[`V2__accounts.sql`](../src/main/resources/db/migration/V2__accounts.sql). All ids are
`BIGSERIAL`, money is `NUMERIC(14,2)`, timestamps are `TIMESTAMPTZ`.

```mermaid
erDiagram
    users ||--o{ mailbox : has
    users ||--o{ account : owns
    users ||--o{ category : owns
    users ||--o{ txn : owns
    users ||--o{ friend : owns
    users ||--o{ card_statement : owns
    account |o--o{ txn : "paid from"
    category |o--o{ txn : "filed under"
    account |o--o{ card_statement : "billed to"
    txn ||--o{ split : "shared as"
    friend ||--o{ split : owes
    friend ||--o{ settlement : repays
    txn |o--o{ settlement : "seen as"
```

`ingestion_failure` has no foreign keys: it holds events that could not be assigned or read.

## Tables

### `users`

| Column | Type | Notes |
|---|---|---|
| `email` | text | unique on `lower(email)` |
| `password_hash` | text | `{bcrypt}...` |
| `display_name` | text | |
| `role` | text | `USER`, `ADMIN` |
| `active` | boolean | an inactive user cannot log in |
| `created_at` | timestamptz | |

### `mailbox`

`user_id`, `mailbox_id` (unique across all users). Maps a fetcher mailbox to its owner. A user can have several.

### `account`

`user_id`, `name`, `bank`, `instrument` (`BANK_ACCOUNT`, `CREDIT_CARD`, `CASH`), `last4` (null for cash),
`card_product` (nullable), `opening_balance` (default 0), `opening_date` (nullable). Unique on
`(user_id, bank, instrument, last4)`, and on `(user_id, bank, instrument)` where `last4` is null. Created by ingestion or
by the user. The current balance is not stored.

### `category`

`user_id`, `name`, `kind` (`EXPENSE`, `INCOME`). Unique on `(user_id, name)`, case-sensitive.

### `txn`

The ledger row.

| Column | Notes |
|---|---|
| `account_id`, `category_id` | nullable |
| `kind` | `EXPENSE`, `INCOME`, `REFUND`, `TRANSFER`, `INVESTMENT` |
| `direction` | `DEBIT`, `CREDIT` |
| `status` | `NEW`, `REVIEWED`, `IGNORED` |
| `source` | `BANK`, `MANUAL`, `IMPORT` |
| `amount` | above 0; the sign is `direction` |
| `txn_date` | date used for filtering and summaries |
| `occurred_at` | nullable |
| `channel` | `UPI`, `CARD`, `NEFT`; null for manual and imported rows |
| `counterparty_name`, `counterparty_vpa`, `reference_no`, `note` | nullable |
| `dedupe_key` | the event's key; `import:<importKey>` for imported rows; null for manual rows. Unique with `user_id` |
| `rule_id`, `matched_text` | which parser rule, and the sentence it matched. Not returned by the API |
| `version` | optimistic lock |
| `created_at`, `updated_at` | |

Indexes: `(user_id, txn_date)`, `(user_id, status)`.

### `friend`

`user_id`, `name`, `active`. Unique on `(user_id, name)`. A friend is a name, not a login.

### `split`

`user_id`, `txn_id`, `friend_id`, `amount` above 0. Unique on `(txn_id, friend_id)`. Deleted with its `txn`.

### `settlement`

`user_id`, `friend_id`, `txn_id` (nullable: cash), `amount` above 0, `settled_on`, `note`. Unique on
`(txn_id, friend_id)`.

### `card_statement`

`user_id`, `dedupe_key`, `account_id` (nullable), `card_product`, `period` (`yyyy-MM`), `total_due`, `minimum_due`,
`due_date`. Unique on `(user_id, dedupe_key)`. A statement moves no money.

### `ingestion_failure`

`reason`, `detail`, `mailbox_id`, `payload`, `topic`, `partition_no`, `record_offset`, `created_at`. Unique on
`(topic, partition_no, record_offset)`, so a record that fails again updates its row.

## Ownership in the database

`account`, `category`, `friend` and `txn` are unique on `(id, user_id)`, and every reference to them is a composite foreign
key, for example:

```sql
FOREIGN KEY (account_id, user_id) REFERENCES account (id, user_id)
```

A row can therefore never point to another user's data, even through a bug.

## Deletion

- Every `user_id` cascades from `users`: deleting a user removes all they own. References between owned tables use
  `NO ACTION`, which is checked at the end of the statement, so the cascade works in one delete.
- `ingestion_failure` rows are deleted by code, found through the user's mailbox ids.
- There is no soft delete. Bank rows are set to `IGNORED` instead. Friends are deactivated. Accounts and categories cannot
  be deleted.

## Changing the schema

Add a new migration (`V3__...sql`); never edit one that a database has applied, because Flyway checks its checksum.
Keep the entities in step, or the service will not start.
