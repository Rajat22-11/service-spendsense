# Design

## Context

See proposal.md for the motivation and `docs/ledger-service-brief.md` for the source brief. Facts found in the code that shape the design:

- The existing 34 tests pass on Spring Boot 4.0.2 with H2 (checked 2026-12-27, before any change).
- The parser runs Spring Boot 4.1.0, Java 21, Jackson 3 and Spring Kafka 4.1. Its Kafka block, error handler and `scripts/live.ps1` are the models to copy.
- The parser names the same card differently by event: refunds carry product `PIXEL` with `last4`; bill payments and statements carry `Pixel Play` without `last4`.
- UPI alerts can carry masked VPAs such as `****0000@okbank`.
- `spendsense.transactions` has 2 partitions, is keyed by account, and keeps events for 3 days (`retention.ms`, checked on Aiven, 2026-12-28).

```text
[spendsense.transactions] -> ingest -> services -> Postgres
                                          ^
                        Next.js UI -> REST API (Basic auth, scoped to the user)
```

## Goals / Non-Goals

**Goals:**
- One service and one database, with Kafka only as the way in.
- Ownership enforced twice: by user-scoped queries and by composite foreign keys.
- Adding a user with a new mailbox needs two configuration entries and no code.

**Non-Goals:**
- Publishing events, caching, or any second instance of the service.
- Interfaces with one implementation, mapper libraries, or generic base classes.

## Decisions

### Readings of the brief

Decided with the project owner on 2026-12-27:

| Question | Decision |
|---|---|
| The brief names two base packages | `com.spendsense.ledger`; where section 5 says `com.finance.app`, read this |
| The default categories are not listed | The 21 top-level names listed under "Default categories" |
| Must kind agree with direction? | Yes: `EXPENSE` needs `DEBIT`; `INCOME` and `REFUND` need `CREDIT`; `TRANSFER` allows both |
| Masked VPAs in category matching | Never matched; the name is tried instead |

Added on 2026-12-27, when the owner decided to use the service through a Next.js UI:

| Point | Reading |
|---|---|
| Login from the UI | Stays HTTP Basic, as in the brief. The Next.js server calls the API and keeps the login in an encrypted `httpOnly` cookie, so browser scripts never see the password. Direct browser calls from `APP_CORS_ORIGIN` also work |
| More than one origin | One, as in the brief. Local development sets `APP_CORS_ORIGIN=http://localhost:3000` in `.env` |
| API description | A table in the README. No OpenAPI library, because it would be a new dependency |
| Log format | `key=value` lines, as now. No log service |

Assumed where the brief is silent or disagrees with itself. Change them here before applying:

| Point | Reading |
|---|---|
| Section 3 makes manual rows fully editable; section 9 lists only four `PATCH` fields | `PATCH` also accepts the other fields. For a bank row they give 409 |
| "Prefix match" does not say which name is the prefix | Either one, because `PIXEL` and `Pixel Play` arrive in both roles |
| Status of a manual row | `REVIEWED`: the user has just typed it |
| `PATCH` with a null field | Same as leaving it out. An empty `note` clears the note. A category can be replaced, not cleared |
| "Total friends owe" | Sum of positive balances, as of now |
| Income minus linked settlements | Only settlements linked to the counted `INCOME` rows; others would be subtracted without having been added |
| Deleting a manual row with a linked settlement | 409; the settlement is removed first |
| "A user id is never read from the request" | Holds everywhere except `/api/admin/**`, where the id names the user being managed |
| "Only `ingest` imports Kafka classes" | Of the feature packages. `config/KafkaConfig` holds the error handler |
| Missing owner variables on first start | Startup fails, because the service could store nothing |
| 400 or 409 | 400 when the request is wrong by itself; 409 when it conflicts with stored data |
| Deactivated user | Cannot log in; their events are still stored |

### Packages (`com.spendsense.ledger`)

```text
config/       SecurityConfig, KafkaConfig, JsonConfig, AppProperties, OwnerBootstrap, RequestLogFilter
user/         User, Mailbox, repos, UserService, AuthController, MeController, UserController (admin),
              MailboxController, CurrentUser
common/       ApiExceptionHandler, ErrorCode, ApiException, Problems, DatabaseErrors,
              FallbackErrorController
ingest/       EventListener, LedgerEvent (records), EventImporter, IngestionFailure + repo + controller
transaction/  Transaction, TransactionRepository, TransactionService, TransactionController, DTOs
account/      Account, repo, service, controller
category/     Category, repo, controller
friend/       Friend, Split, Settlement, repos, FriendService, FriendController
statement/    CardStatement, repo, controller
summary/      SummaryService, SummaryController
```

- `ingest` depends on `user`, `transaction`, `account` and `statement`. Nothing depends on `ingest`.
- Services hold the rules and `@Transactional`. Controllers are thin and pass `CurrentUser.id()` into services.
- Repositories expose user-scoped finders such as `findByIdAndUserId`. Services never call `findById` on owned data.
- `transaction` and `friend` need each other's tables. `TransactionService` uses the split and settlement repositories, and `FriendService` uses `TransactionRepository`. Neither service injects the other, so there is no bean cycle.
- Deleting a user must delete rows of `ingestion_failure`, which `ingest` owns. `MailboxRepository` does this with a native delete by mailbox id, which keeps `user` free of any import from `ingest`.
- Entities store foreign keys as plain ids (`Long accountId`), not associations. This fits the composite keys and avoids lazy loading. Lombok is used only for `@Getter` on entities.
- DTOs and events are records with a static `from(entity)` where needed.

### Schema

One migration, `V1__schema.sql`. `ddl-auto: validate`, so a mapping mistake stops startup.

```sql
CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    email         TEXT        NOT NULL,
    password_hash TEXT        NOT NULL,
    display_name  TEXT        NOT NULL,
    role          TEXT        NOT NULL,              -- USER, ADMIN
    active        BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ NOT NULL
);
CREATE UNIQUE INDEX users_email_key ON users (lower(email));

CREATE TABLE mailbox (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    mailbox_id TEXT   NOT NULL UNIQUE
);

CREATE TABLE account (
    id           BIGSERIAL PRIMARY KEY,
    user_id      BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name         TEXT   NOT NULL,
    bank         TEXT   NOT NULL,
    instrument   TEXT   NOT NULL,                    -- BANK_ACCOUNT, CREDIT_CARD
    last4        TEXT   NOT NULL,
    card_product TEXT,
    UNIQUE (user_id, bank, instrument, last4),
    UNIQUE (id, user_id)
);

CREATE TABLE category (
    id      BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name    TEXT   NOT NULL,
    kind    TEXT   NOT NULL,                         -- EXPENSE, INCOME
    UNIQUE (user_id, name),
    UNIQUE (id, user_id)
);

CREATE TABLE txn (
    id                BIGSERIAL PRIMARY KEY,
    user_id           BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    account_id        BIGINT,
    category_id       BIGINT,
    kind              TEXT           NOT NULL,       -- EXPENSE, INCOME, REFUND, TRANSFER
    direction         TEXT           NOT NULL,       -- DEBIT, CREDIT
    status            TEXT           NOT NULL,       -- NEW, REVIEWED, IGNORED
    source            TEXT           NOT NULL,       -- BANK, MANUAL
    amount            NUMERIC(14, 2) NOT NULL CHECK (amount > 0),
    txn_date          DATE           NOT NULL,
    occurred_at       TIMESTAMPTZ,
    channel           TEXT,                          -- UPI, CARD, NEFT; null for manual rows
    counterparty_name TEXT,
    counterparty_vpa  TEXT,
    reference_no      TEXT,
    note              TEXT,
    dedupe_key        TEXT,                          -- null for manual rows
    rule_id           TEXT,
    matched_text      TEXT,
    version           BIGINT         NOT NULL,
    created_at        TIMESTAMPTZ    NOT NULL,
    updated_at        TIMESTAMPTZ    NOT NULL,
    UNIQUE (user_id, dedupe_key),
    UNIQUE (id, user_id),
    FOREIGN KEY (account_id, user_id) REFERENCES account (id, user_id),
    FOREIGN KEY (category_id, user_id) REFERENCES category (id, user_id)
);
CREATE INDEX txn_user_date_idx ON txn (user_id, txn_date);
CREATE INDEX txn_user_status_idx ON txn (user_id, status);

CREATE TABLE friend (
    id      BIGSERIAL PRIMARY KEY,
    user_id BIGINT  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name    TEXT    NOT NULL,
    active  BOOLEAN NOT NULL DEFAULT TRUE,
    UNIQUE (user_id, name),
    UNIQUE (id, user_id)
);

CREATE TABLE split (
    id        BIGSERIAL PRIMARY KEY,
    user_id   BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    txn_id    BIGINT         NOT NULL,
    friend_id BIGINT         NOT NULL,
    amount    NUMERIC(14, 2) NOT NULL CHECK (amount > 0),
    UNIQUE (txn_id, friend_id),
    FOREIGN KEY (txn_id, user_id) REFERENCES txn (id, user_id) ON DELETE CASCADE,
    FOREIGN KEY (friend_id, user_id) REFERENCES friend (id, user_id)
);
CREATE INDEX split_user_friend_idx ON split (user_id, friend_id);

CREATE TABLE settlement (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    friend_id  BIGINT         NOT NULL,
    txn_id     BIGINT,
    amount     NUMERIC(14, 2) NOT NULL CHECK (amount > 0),
    settled_on DATE           NOT NULL,
    note       TEXT,
    UNIQUE (txn_id, friend_id),
    FOREIGN KEY (txn_id, user_id) REFERENCES txn (id, user_id),
    FOREIGN KEY (friend_id, user_id) REFERENCES friend (id, user_id)
);
CREATE INDEX settlement_user_friend_idx ON settlement (user_id, friend_id);

CREATE TABLE card_statement (
    id           BIGSERIAL PRIMARY KEY,
    user_id      BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    dedupe_key   TEXT           NOT NULL,
    account_id   BIGINT,
    card_product TEXT           NOT NULL,
    period       TEXT           NOT NULL,            -- yyyy-MM
    total_due    NUMERIC(14, 2) NOT NULL,
    minimum_due  NUMERIC(14, 2) NOT NULL,
    due_date     DATE           NOT NULL,
    UNIQUE (user_id, dedupe_key),
    FOREIGN KEY (account_id, user_id) REFERENCES account (id, user_id)
);

CREATE TABLE ingestion_failure (
    id            BIGSERIAL PRIMARY KEY,
    reason        TEXT        NOT NULL,              -- INVALID_EVENT, UNKNOWN_MAILBOX, UNEXPECTED_ERROR
    detail        TEXT        NOT NULL,
    mailbox_id    TEXT,
    payload       TEXT,
    topic         TEXT        NOT NULL,
    partition_no  INTEGER     NOT NULL,
    record_offset BIGINT      NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    UNIQUE (topic, partition_no, record_offset)
);
```

- Foreign keys between owned tables use the default `NO ACTION`, not `RESTRICT`. It is checked at the end of the statement, so the cascade from `users` can remove everything in one delete. `UserTest` proves it with a fully populated user.
- A null `account_id` or `txn_id` skips the composite check, as intended.

### Default categories

Created in code by `UserService` for every new user, including the first admin:

- `EXPENSE`: Food & Dining, Groceries, Transportation, Housing, Utilities, Healthcare, Shopping, Entertainment, Education, Personal Care, Insurance, Subscriptions, Travel, Taxes, Donations & Charity, Other Expenses
- `INCOME`: Salary & Wages, Business Income, Investments, Gifts Received, Other Income

### Mapping the event

Input: the parser's `ParsedEvent`. `LedgerEvent` holds only the fields the ledger uses and ignores the rest.

| Event | Stored as |
|---|---|
| nature `SPEND` | kind `EXPENSE` |
| nature `INCOME` | kind `INCOME` |
| nature `REFUND` | kind `REFUND` |
| nature `BILL_PAYMENT` | kind `TRANSFER` |
| eventType `CARD_STATEMENT` | `card_statement` row only |

| Event field | Column |
|---|---|
| `dedupeKey` | `dedupe_key` |
| `transaction.transactionDate` | `txn_date` |
| `transaction.occurredAt` | `occurred_at` |
| `transaction.direction`, `channel`, `referenceNo` | `direction`, `channel`, `reference_no` |
| `counterparty.name`, `counterparty.vpa` | `counterparty_name`, `counterparty_vpa` (may be null) |
| `source.matchedText` | `matched_text` |
| `parser.ruleId` | `rule_id` |
| `account.cardProduct`, `statement.*` | the `card_statement` columns |

- `amount` arrives as a string and is read into `BigDecimal`, never `double`. More than 2 decimals is invalid, because Postgres would round it silently.
- Required in every event: `schemaVersion`, `eventType`, `dedupeKey`, `source.mailboxId`, `account.bank`, `account.instrument`. For a transaction also `direction`, `nature`, `channel`, `amount`, `transactionDate`. For a statement also `account.cardProduct`, `period`, `totalDue`, `minimumDue`, `dueDate`.
- The default account name is bank, product or instrument, and digits, for example `HDFC Pixel Play 1234`.
- A UPI debit to yourself or to pay a card arrives as `SPEND`. The user changes it to `TRANSFER` in review.

### Import flow

`EventImporter` receives the raw string, so the payload can be stored whatever its state.

1. Read the JSON as a tree. Take `mailboxId` from it if possible, so that a failure can be deleted with its owner.
2. Check `schemaVersion` before binding, since a later version may have another shape. Then bind to `LedgerEvent` and validate.
3. Find the owner by mailbox. Without one, save `UNKNOWN_MAILBOX`.
4. In one database transaction: return if the `dedupeKey` exists; resolve the account; suggest a category; insert.

Invalid events and unknown mailboxes are saved in their own transaction, and the record is then committed. If two threads insert the same key, the unique constraint fails one of them; its next attempt finds the row and ends quietly.

Failures are written as an upsert on (topic, partition, offset). NUL characters are removed from the payload first: Postgres rejects them, and the failure itself could then never be saved, which would block the partition.

`detail` names the field and the problem, never the value.

Alternative considered: a typed Kafka deserializer, as in the parser. Rejected because the raw payload is lost when it fails.

### Kafka

- String key and value deserializers, `enable-auto-commit: false`, `ack-mode: record`, `concurrency: 2`, `auto-offset-reset: earliest`, `auto-startup: ${KAFKA_LISTENER_ENABLED:true}`.
- `DefaultErrorHandler` with exponential backoff, factor 2, from 1 s to 60 s. 60 s stays well below `max.poll.interval.ms` (5 minutes).
- Unlimited attempts when the cause chain holds a connection or transient database error: `CannotCreateTransactionException`, `DataAccessResourceFailureException`, `TransientDataAccessException`, `RecoverableDataAccessException`, `SQLTransientException`, `SQLRecoverableException`, or SQLState class 08, 53 or 57.
- Everything else gets 3 attempts, then the recoverer saves `UNEXPECTED_ERROR`. The default "do not retry" exception types are removed, as in the parser. If the recoverer itself fails because the database is gone, the record is not committed and comes back.
- Profile `aiven`: the parser's block unchanged (SASL_SSL, SCRAM-SHA-256, PEM CA). The Aiven user may read topic `spendsense.transactions` and group `spendsense-ledger`, and may not write.

### First admin before the listener

`OwnerBootstrap` is a `SmartInitializingSingleton`, not an `ApplicationRunner`. Listener containers start before runners are called, so with a runner the first events of a new installation would fail as `UNKNOWN_MAILBOX`.

### Security

- Stateless HTTP Basic with `DaoAuthenticationProvider` and the delegating encoder (`{bcrypt}...`). Emails are trimmed and stored as typed; lookups use `lower(email)`.
- `CurrentUser` reads the id from the authenticated principal. No controller accepts a user id outside `/api/admin/**`.
- CSRF protection is off: there are no cookies, and changes need a JSON body or a method that forces a preflight request.
- 401 and 403 are written by the security entry point and access-denied handler, because they do not pass through `ApiExceptionHandler`. Both use `Problems`, so the format is the same.
- The entry point also receives `InternalAuthenticationServiceException` when the user cannot be loaded. It answers 503 then. Before, a database outage looked like a wrong password.
- The 401 challenge uses the scheme `xBasic`, not `Basic`, because `Basic` makes browsers open their own login dialog. Clients that send the header unasked, such as `fetch` and `curl -u`, are not affected.
- `AuthController` exists only when sign-up is on. A check inside it would run after validation, so an invalid body would get 400 and reveal the endpoint.
- BCrypt accepts at most 72 bytes, so longer passwords are rejected with 400.
- Logging: only error types, codes, route patterns, ids, topic, partition and offset. Hibernate's SQL error logger is turned off and the JDBC setting `logServerErrorDetail=false` is applied, because Postgres puts the offending values into constraint messages. `toString` on event and failure types holds no content.

### Consistency of amounts

Every change to a split, a linked settlement, or the amount, kind or direction of a row first loads the `txn` row with a pessimistic write lock through `findByIdAndUserId`. The sums are checked under that lock.

`PATCH` compares the sent `version` with the stored one and returns 409 if they differ. `@Version` covers the race between the two.

### API

JSON. Money as strings. Errors as described under "Errors". Lists take `page` and `size` (default 20, at most 100) and are newest first, by date where there is one and otherwise by id.

| Method and path | Use |
|---|---|
| `POST /api/auth/register` | sign-up; 404 when disabled |
| `GET, DELETE /api/me` | profile; delete account |
| `PUT /api/me/password` | needs the current password |
| `GET /api/admin/users`, `PATCH /api/admin/users/{id}` | admin: list, set `active` |
| `GET, POST, DELETE /api/admin/mailboxes` (`/{id}`) | admin: map a mailbox to a user |
| `GET /api/transactions?month&status&kind&accountId&categoryId` | list |
| `GET /api/transactions/{id}` | one, with splits and my share |
| `POST /api/transactions` | manual entry |
| `PATCH /api/transactions/{id}` | category, note, kind, status; all fields for manual rows |
| `DELETE /api/transactions/{id}` | manual only (409 for bank) |
| `PUT /api/transactions/{id}/splits` | replace all shares; an empty list clears |
| `GET, POST, PATCH /api/friends` (`/{id}` for patch) | list with balance, add, rename or deactivate |
| `GET /api/friends/{id}/history` | shares and settlements |
| `POST, DELETE /api/settlements` (`/{id}` for delete) | record or undo a repayment |
| `GET, PATCH /api/accounts` (`/{id}` for patch) | list, rename |
| `GET, POST, PATCH /api/categories` (`/{id}` for patch) | list, add, rename |
| `GET /api/statements` | card statements |
| `GET /api/summary?month=2026-12` | monthly summary |
| `GET, DELETE /api/admin/ingestion-failures` (`/{id}` for delete) | inspect, dismiss |
| `POST /api/admin/ingestion-failures/{id}/retry` | process again |

`JsonConfig` writes every `BigDecimal` as a string with 2 decimals. Summary figures, balances and history are computed in SQL, not by loading rows. Settlement sums are aggregated per row before joining, so a row linked to two friends is not counted twice.

### Errors

`ApiException` holds an `ErrorCode` and replaces `NotFoundException`, `ConflictException` and the uses of `ResponseStatusException`. `ErrorCode` is an enum with the HTTP status and the default `detail`. `Problems` builds every `ProblemDetail`, including `code` and `requestId`.

```json
{
  "status": 409, "title": "Conflict", "code": "STALE_VERSION",
  "detail": "Changed since it was loaded; load it again",
  "instance": "/api/transactions/12", "requestId": "0b6c1c1e-6f0e-4d8e-9a53-0c3c5a1f2b77"
}
```

| Status | Codes |
|---|---|
| 400 | `VALIDATION_FAILED`, `INVALID_PARAMETER` (both with `errors`), `MALFORMED_BODY`, `BAD_REQUEST` (refused by the server or framework before it was read), `KIND_DIRECTION_MISMATCH`, `INVALID_STATUS`, `DUPLICATE_SHARE`, `WRONG_CURRENT_PASSWORD`, `INVALID_PASSWORD` |
| 401 | `LOGIN_REQUIRED` (no credentials), `LOGIN_FAILED` (unknown email, wrong password or inactive user) |
| 403 | `FORBIDDEN` |
| 404 | `NOT_FOUND` |
| 405, 406, 415 | `METHOD_NOT_ALLOWED`, `NOT_ACCEPTABLE`, `UNSUPPORTED_MEDIA_TYPE` |
| 409 | `STALE_VERSION`, `NAME_TAKEN`, `EMAIL_TAKEN`, `MAILBOX_TAKEN`, `BANK_FACT_READ_ONLY`, `BANK_ROW_NOT_DELETABLE`, `ROW_IS_SPLIT`, `ROW_HAS_REPAYMENTS`, `NOT_AN_EXPENSE`, `SHARES_EXCEED_AMOUNT`, `NOT_A_CREDIT`, `REPAYMENT_EXISTS`, `REPAYMENTS_EXCEED_AMOUNT`, `EVENT_STILL_REJECTED`, `CONFLICT` (any other constraint) |
| 500 | `UNEXPECTED_ERROR` |
| 503 | `SERVICE_UNAVAILABLE`, with `Retry-After: 10` |

- A wrong current password stays 400: the login itself is valid, and a 401 would make the UI log the user out.
- `NAME_TAKEN` is found from the name of the violated constraint. The constraint name itself is not sent. `EMAIL_TAKEN` and `MAILBOX_TAKEN` are normally found by a check, and by the constraint when two requests race.
- Field errors of unreadable JSON come from the path in the Jackson exception. Its message is not used, because it repeats the value.
- "Database unavailable" is the check `KafkaConfig` already has, moved to `common/DatabaseErrors` so that the API and the listener agree. A stale version is also a transient exception in Spring, so it is handled first.
- Hikari `connection-timeout` drops from 30 s to 10 s, so that the UI gets the 503 in time. The listener retries without limit either way.
- Errors that reach `/error` are written by `FallbackErrorController` through `Problems`. `RequestLogFilter` answers exceptions that leave the filter chain, because the container would log their messages.
- A refused CORS origin is answered by Spring: 403 with a plain text body, which no browser script can read.

### Browser access

CORS allows the headers `Authorization`, `Content-Type` and `X-Request-Id`, exposes `X-Request-Id` and `Retry-After`, and lets preflight answers be cached for an hour. Cookies are not allowed.

### Request ids and logs

`RequestLogFilter` runs before the security filters, so that rejected logins are covered too. It takes or makes the id, puts it into the MDC and the response header, and logs one line at the end:

```text
request method=PATCH route=/api/transactions/{id} status=409 code=STALE_VERSION ms=38 userId=1
```

- The id appears on every line through `logging.pattern.correlation`. The MDC is cleared after each request.
- The route is the matched pattern, never the path. The query string is left out.
- Level: `INFO`, and `ERROR` for 500 and 503. `/actuator/health` is `DEBUG`, because Render calls it all the time.
- An unexpected error is logged with the types of the exception and its root cause, and the first stack frame inside `com.spendsense.ledger`. Messages are never logged.
- `EventImporter` logs `event outcome=STORED|DUPLICATE type=... topic=... partition=... offset=...` at `INFO`, after the commit. Failures keep their warning.
- `UserService` logs creation, activation, password change and deletion of users and mapping of mailboxes, with ids only.

### Configuration

One `application.yml`. Zone `Asia/Kolkata`, Hikari maximum pool size 5, `open-in-view: false`, health without details.

| Variable | Meaning |
|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | JDBC; `sslmode=require` on Aiven |
| `APP_OWNER_EMAIL`, `APP_OWNER_PASSWORD_HASH` | first admin; `{bcrypt}...` value, no default |
| `APP_OWNER_MAILBOX_ID` | default `primary` |
| `APP_REGISTRATION_ENABLED` | default false |
| `APP_CORS_ORIGIN` | UI origin; none when absent |
| `KAFKA_BOOTSTRAP_SERVERS`, `KAFKA_USERNAME`, `KAFKA_PASSWORD`, `KAFKA_CA_CERT` | as in the parser |
| `KAFKA_LISTENER_ENABLED` | default true; false for API work without Kafka |
| `SPRING_PROFILES_ACTIVE`, `PORT`, `LOG_LEVEL` | usual |

Defaults exist only for local values that are not secrets.

### Tests

Testcontainers Postgres (`testcontainers-postgresql`, `spring-boot-testcontainers`) with Flyway on, one container shared by all test classes. No H2. All data is fake. The test classes are the eight in section 10 of the brief, plus `LedgerApplicationTest` (the context starts and the entities match the schema), `SignUpTest` (sign-up turned on, which needs its own context), `ApiErrorTest` (format, codes and fields of errors), `OutageTest` (503 while the database is paused) and `RequestLogTest` (request ids and log lines). Surefire runs two forks, each with its own database.

## Risks / Trade-offs

- [Events expire 3 days after publishing] → Ingestion runs against Aiven right after it is built. Older mails need a resend by the fetcher.
- [Render's free service sleeps and then consumes nothing] → cron-job.org ping a few minutes after the parser's, minutes 10 and 15.
- [A database outage stops ingestion for that partition] → Intended: order is kept and nothing is lost, as long as it is shorter than the topic's retention.
- [Failure payloads hold bank data and are visible to admins] → Needed for retry. They are deleted on success, on dismissal and with their owner. A failure without a readable mailbox id cannot be tied to a user and must be dismissed by hand.
- [Events that arrive after a user is deleted become `UNKNOWN_MAILBOX` failures with their data] → Stop fetching that mailbox first. The README says so.
- [Two users forward into one mailbox] → Their events cannot be told apart. Documented as not supported.
- [Matching by name can suggest a wrong category] → The row stays `NEW`, so the user sees it in review.
- [Refunding a split expense does not reduce friends' shares] → Known limit; the split is edited by hand.
- [The first request after a pause waits for Render to start the service, about a minute or more] → The UI needs a long timeout and a "waking up" message for that request. The README says so.
- [A UI may start to depend on `detail`] → Only `code` is promised to stay the same.
- [A URL the web server cannot parse, such as `/api/%zz`, gets Tomcat's own HTML 400 and never reaches the application] → No UI builds such a URL. Left as it is.
- [HTTP Basic sends the password with each request] → HTTPS only, and to be replaced before going public.

## Migration Plan

1. The owner renames the GitHub repository. GitHub redirects the old URL.
2. Create an empty Aiven Postgres database and an Aiven Kafka user with read access to the topic and the group.
3. Run the service locally against Aiven with `scripts/live.ps1` and compare rows with the topic's distinct `dedupeKey` values.
4. Deploy to Render with the Blueprint, set the secrets, add the cron job.

Rollback: stop the service. Kafka and the other services are untouched. After dropping the database, a new consumer group or an offset reset loads the retained events again. Edits made by users would be lost, so back up the database first once it is in use.
