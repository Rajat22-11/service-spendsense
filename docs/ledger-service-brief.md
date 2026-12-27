# service-spendsense (requirements, HLD, LLD)

Rebuild `Personal-Finance-Backend` as `service-spendsense`: a small, multi-user ledger. It consumes parsed bank events from Kafka, stores them
in Postgres, and serves APIs to review them and split expenses with friends. No UI in this change.

## 0. Setup

```powershell
# rename the repo to service-spendsense on GitHub first
git clone https://github.com/Rajat22-11/service-spendsense
cd service-spendsense
git checkout -b ledger-rebuild
.\mvnw.cmd test                      # note the result before changing anything
mkdir docs                           # copy this file to docs\ledger-service-brief.md
openspec init
```

Docker Desktop is needed for the local database and the tests.

### Propose command (type in the AI chat)

```text
/opsx:propose ledger-rebuild

Rebuild this service as described in docs/ledger-service-brief.md. It is the source of truth.
- proposal.md: why, scope, non-goals, and everything removed (sections 1-2).
- specs/: one capability each for users-auth, event-ingestion, transactions, accounts-categories,
  friend-splits and summary-statements. Every requirement in section 3 gets WHEN/THEN scenarios.
- design.md: sections 4-9, keeping the packages, schema, API and mapping rules exactly.
- tasks.md: the build order in section 11. Each task is small, leaves the build green and names the test
  that proves it.
Rules: package by feature, Java records for DTOs and events, constructor injection, thin controllers,
rules inside services, no interface with a single implementation, no mapper library.
Multi-user: every query is scoped to the logged-in user; a user id is never read from the request.
Artifact id and name: service-spendsense. Base package: com.spendsense.ledger.
Reuse the Kafka SASL settings from the parser (section 8). Use only fake data in code and tests.
Ask me before adding anything that is not in the brief.
Create planning artifacts only. Do not write implementation code.
```

Some tools spell it `/opsx-propose`; `openspec init` prints the right form.

## 1. Decisions (change them here before proposing)

| Decision | Choice | Why |
|---|---|---|
| Users | Multi-user from the start; you are the first | Going public needs no schema rewrite |
| Login | HTTP Basic (email, password) against `users` | Simple now; swap for tokens when a public UI exists |
| Sign-up | Endpoint exists, off by default | Turn on when you go public |
| Friends | Names owned by a user, not accounts | Friends do not need to log in |
| Old database | Discard; write a new `V1` | Assumes no database holds data you need |
| Unused features | Remove budgets, goals, recurring, tags, notifications | Tables with no code |
| Delete | No soft delete. Bank rows are ignored, not deleted | One status field replaces `is_active` and `deleted_at` |
| Bad events | `ingestion_failure` table, no new topic | Visible through the API |
| Database host | Aiven free Postgres | Render free Postgres expires after 30 days |

## 2. Cleanup

Keep and rework: `User`, `UserRepository`, `UserService` (BCrypt hashing, no open list or edit by id).

Remove: the `userId` request parameter, `UserController`'s open endpoints, `BaseEntity`, all current enums, `ResourceNotFoundException` (replace),
`V1`, `V2` (including all sample data), H2, `spring-dotenv`, devtools, the pgAdmin service, the current tests,
`@EnableJpaAuditing`, per-controller try/catch, hand-built mapping in controllers.

Upgrade Spring Boot 4.0.2 to 4.1.0 (same as the parser). Keep Lombok only for `@Getter` on entities.

**In:** users and login, mailbox ownership, ingestion, accounts, categories, transactions (bank and manual), review, friend splits, settlements,
card statements, monthly summary, login, Docker, Render, README.
**Out:** UI, budgets, goals, reminders, other banks, email verification, password reset, friends with logins.

## 3. Requirements

**R0 Users.** Passwords are BCrypt hashes and never returned. Email is unique, ignoring case.
- Every account, category, row, friend, split, settlement, statement and mailbox belongs to one user.
- Another user's id in any path or body returns 404, the same as a missing one.
- On first start with no users, create an `ADMIN` from `APP_OWNER_EMAIL` and `APP_OWNER_PASSWORD_HASH`,
  owning mailbox `APP_OWNER_MAILBOX_ID` (default `primary`).
- A new user gets their own copy of the default categories.
- Sign-up creates a `USER` only, and only when `APP_REGISTRATION_ENABLED` is true.
- A user can change their password, or delete their account and all of its data, including saved failures for
  their mailboxes.
- An inactive user cannot log in.

**R1 Ingestion.** Consume `spendsense.transactions` with group `spendsense-ledger`, earliest offset for a new group.
- The owner is the user mapped to `source.mailboxId`. No mapping: `ingestion_failure/UNKNOWN_MAILBOX`.
  Never fall back to a default user.
- Commit only after the event, or its failure, is saved.
- Same `dedupeKey` again for the same user: ignored; the stored row and their edits do not change.
- Invalid event (unreadable JSON, `schemaVersion` above 1, unknown enum, amount not above 0, missing
  required field): saved to `ingestion_failure` with its payload, then committed.
- Database unavailable: not committed, retried with backoff without limit.
- Any other error: 3 attempts, then `ingestion_failure`.
- An admin can retry a saved failure; success removes it.

**R2 Accounts.** An event with `last4` uses the user's account matching (bank, instrument, last4), creating it if absent.
Without `last4` (card bill payment, statement): use the user's only credit card whose product name matches by
case-insensitive prefix, else leave the account empty. Never fail an event for this.

**R3 Review.** New bank rows are `NEW`. Their user can set category, note, kind and status (`REVIEWED`, `IGNORED`).
Bank rows: amount, date, direction and reference are read-only. Manual rows (cash) are fully editable and deletable.
A new row copies the category of the latest reviewed row of the same user with the same VPA, else the same name.

**R4 Splits.** Only an `EXPENSE` can be split. Each friend appears once; the sum of shares is at most the amount.
`my share = amount - sum(shares)`. Changing the kind of a split row away from `EXPENSE` is rejected (409).

**R5 Settlements.** A friend's repayment can be entered by hand or linked to a `CREDIT` row.
`balance = sum(shares) - sum(settlements)`; negative means you owe them.
Settlements linked to one row never exceed its amount. Linking marks the row `REVIEWED`.

**R6 Summary.** For a month, excluding `IGNORED`: spent (your share of expenses), refunds, net spend,
income (credits of kind `INCOME` minus linked settlements), spend by category, count of `NEW` rows,
total friends owe. `TRANSFER` is in none of them.

**R7 Statements.** A `CARD_STATEMENT` event is stored with total due, minimum due and due date. It moves no money.

**R8 Security.** Everything needs login except `/actuator/health` and sign-up. `/api/admin/**` needs `ADMIN`. CORS allows one configured origin.
Logs never hold names, VPAs, account digits, payloads or credentials.

## 4. HLD

```text
[spendsense.transactions] -> ingest -> services -> Postgres
                                          ^
                        UI (later) -> REST API (Basic auth, scoped to the user)
```

One service, one database. Kafka is only the way in; the API never publishes.

**Adding a user later** takes two entries and no code: a mailbox in the fetcher's `fetcher.mailboxes` list with its
own `id`, and the same id on that user in the ledger. The parser already passes `mailboxId` through.
Do not let two users forward into one mailbox: events could not be told apart. Banks other than HDFC need new
fetcher filters and parser classes.

## 5. Packages (`com.finance.app`)

```text
config/       SecurityConfig, KafkaConfig, AppProperties, OwnerBootstrap
user/         User, Mailbox, repos, UserService, AuthController, MeController, MailboxController, CurrentUser
common/       ApiExceptionHandler (ProblemDetail), NotFoundException, ConflictException
ingest/       EventListener, LedgerEvent (records), EventImporter, IngestionFailure + repo + controller
transaction/  Transaction, TransactionRepository, TransactionService, TransactionController, DTOs
account/      Account, repo, service, controller
category/     Category, repo, controller
friend/       Friend, Split, Settlement, repos, FriendService, FriendController
statement/    CardStatement, repo, controller
summary/      SummaryService, SummaryController
```

Dependencies: `ingest -> user, transaction, account, statement`. Nothing depends on `ingest`.
Only `ingest` imports Kafka classes. Services hold the rules and `@Transactional`.
Controllers pass `CurrentUser.id()` into services. Repositories expose user-scoped finders
(`findByIdAndUserId`); services never call `findById` on owned data.

## 6. Schema (`V1__schema.sql` only; default categories are created per user in code)

All ids `BIGSERIAL`, money `NUMERIC(14,2)`, timestamps `TIMESTAMPTZ`.

| Table | Columns and constraints |
|---|---|
| `users` | email, password_hash, display_name, role (`USER`, `ADMIN`), active, created_at; unique lower(email) |
| `mailbox` | user_id, mailbox_id unique |
| `account` | user_id, name, bank, instrument, last4, card_product; unique (user_id, bank, instrument, last4) |
| `category` | user_id, name, kind; unique (user_id, name) |
| `txn` | user_id, account_id null, category_id null, kind, direction, status, source, amount > 0, txn_date, occurred_at, channel, counterparty_name, counterparty_vpa, reference_no, note, dedupe_key null, rule_id, matched_text, version, created_at, updated_at; unique (user_id, dedupe_key) |
| `friend` | user_id, name, active; unique (user_id, name) |
| `split` | user_id, txn_id (cascade), friend_id, amount > 0; unique (txn_id, friend_id) |
| `settlement` | user_id, friend_id, txn_id null, amount > 0, settled_on, note; unique (txn_id, friend_id) |
| `card_statement` | user_id, dedupe_key, account_id null, card_product, period, total_due, minimum_due, due_date; unique (user_id, dedupe_key) |
| `ingestion_failure` | reason, detail, mailbox_id null, payload, topic, partition_no, record_offset, created_at; unique (topic, partition_no, record_offset) |

Every `user_id` is `NOT NULL` and cascades on user delete. Ownership is enforced by the database too:
`account`, `category`, `friend` and `txn` have unique (id, user_id), and references to them are composite
foreign keys, for example `txn(account_id, user_id) -> account(id, user_id)`.

Indexes: `txn(user_id, txn_date)`, `txn(user_id, status)`, `split(user_id, friend_id)`,
`settlement(user_id, friend_id)`.
`ddl-auto: validate`, so a mapping mistake fails at startup.

## 7. Mapping the event

Input contract: the parser's `ParsedEvent`, `Statement` records. Ignore unknown fields.

| Event | Stored as |
|---|---|
| nature `SPEND` | kind `EXPENSE` |
| nature `INCOME` | kind `INCOME` |
| nature `REFUND` | kind `REFUND` |
| nature `BILL_PAYMENT` | kind `TRANSFER` |
| eventType `CARD_STATEMENT` | `card_statement` row only |

`dedupeKey` -> dedupe_key, `transaction.transactionDate` -> txn_date, `transaction.occurredAt` -> occurred_at,
`counterparty.name/vpa` -> counterparty columns (may be null), `source.matchedText` -> matched_text,
`parser.ruleId` -> rule_id. `amount` arrives as a string; read it into `BigDecimal`, never `double`.

A UPI debit to yourself or to pay a card arrives as `SPEND`; reclassify it to `TRANSFER` in review.

## 8. Kafka and configuration

- String key and value deserializers; parse the JSON in `EventImporter`, so the raw payload can be stored.
- `enable-auto-commit: false`, `ack-mode: record`, `concurrency: 2`.
- `DefaultErrorHandler`, exponential backoff 1 s to 60 s. Unlimited for database connection and transient errors.
- Profile `aiven`: copy the block from the parser's `application.yml` (SASL_SSL, SCRAM-SHA-256, PEM CA).
- Aiven user: read topic `spendsense.transactions` and group `spendsense-ledger`. No write.
- One `application.yml`. Zone `Asia/Kolkata`. Hikari max pool 5. `open-in-view: false`.

| Variable | Meaning |
|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | JDBC; use `sslmode=require` on Aiven |
| `APP_OWNER_EMAIL`, `APP_OWNER_PASSWORD_HASH` | first admin; `{bcrypt}...` value, no default |
| `APP_OWNER_MAILBOX_ID` | default `primary` |
| `APP_REGISTRATION_ENABLED` | default false |
| `APP_CORS_ORIGIN` | UI origin |
| `KAFKA_BOOTSTRAP_SERVERS`, `KAFKA_USERNAME`, `KAFKA_PASSWORD`, `KAFKA_CA_CERT` | as in the parser |
| `KAFKA_LISTENER_ENABLED` | default true; false for API work without Kafka |
| `SPRING_PROFILES_ACTIVE`, `PORT`, `LOG_LEVEL` | usual |

Defaults only for local values that are not secrets. Add `.env.example`, `scripts/live.ps1` (from the parser),
a Dockerfile and `render.yaml` with `healthCheckPath: /actuator/health` and
`JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=50 -XX:+UseSerialGC`. Never commit `.env`.

Render free services sleep. Add a cron-job.org ping a few minutes after the parser's (minutes 10 and 15).

## 9. API

JSON; everything outside sign-up and admin is the logged-in user's data; money as strings; errors as `ProblemDetail` (400, 401, 404, 409); lists paged, newest first.

| Method and path | Use |
|---|---|
| `POST /api/auth/register` | sign-up; 404 when disabled |
| `GET, DELETE /api/me` | profile; delete account |
| `PUT /api/me/password` | needs the current password |
| `GET /api/admin/users`, `PATCH /api/admin/users/{id}` | admin: list, deactivate |
| `GET, POST, DELETE /api/admin/mailboxes` (`/{id}`) | admin: map a mailbox to a user |
| `GET /api/transactions?month&status&kind&accountId&categoryId` | list |
| `GET /api/transactions/{id}` | one, with splits and my share |
| `POST /api/transactions` | manual entry |
| `PATCH /api/transactions/{id}` | category, note, kind, status |
| `DELETE /api/transactions/{id}` | manual only (409 for bank) |
| `PUT /api/transactions/{id}/splits` | replace all shares; empty list clears |
| `GET, POST, PATCH /api/friends` | list with balance, add, rename or deactivate |
| `GET /api/friends/{id}/history` | shares and settlements |
| `POST, DELETE /api/settlements` (`/{id}` for delete) | record or undo a repayment |
| `GET, PATCH /api/accounts` | list, rename |
| `GET, POST, PATCH /api/categories` | list, add, rename |
| `GET /api/statements` | card statements |
| `GET /api/summary?month=2026-12` | R6 |
| `GET, DELETE /api/admin/ingestion-failures` (`/{id}`) | inspect, dismiss |
| `POST /api/admin/ingestion-failures/{id}/retry` | process again |

`PATCH` sends `version`; a stale value returns 409. A split or settlement change locks the `txn` row.

## 10. Tests

Testcontainers Postgres with Flyway on; no H2. All data fake.

| Test | Proves |
|---|---|
| `EventImporterTest` | each nature, statement, missing last4, duplicate keeps edits, invalid cases |
| `KafkaIngestTest` (`@EmbeddedKafka`) | end to end; bad record does not block; nothing lost when the database fails |
| `TransactionApiTest` | filters, read-only bank fields, 409 on stale version |
| `FriendBalanceTest` | split limits, settlements, negative balance, over-linking rejected |
| `SummaryTest` | refunds, transfers, ignored rows, settlements not counted as income |
| `SecurityTest` | 401 without login, 403 for non-admin, health open, CORS, sign-up off by default |
| `IsolationTest` | two users: every endpoint returns 404 for the other's ids; same `dedupeKey` stored once each |
| `UserTest` | hashing, duplicate email, bootstrap once, delete removes all data |

Add GitHub Actions running `mvnw verify`.

## 11. Build order and done

1. Rename, upgrade, remove old code. 2. New schema, Testcontainers, users and login. 3. Mailbox mapping,
ingestion, accounts, statements.
4. Run it against Aiven at once, so retained events are stored before they expire. 5. Transaction, category and
account APIs. 6. Friends, splits, settlements. 7. Summary. 8. Sign-up and admin APIs. 9. Docker, Render, cron, README.

**Done:** tests pass; the retained events give one row per `dedupeKey`; replaying the topic adds nothing;
`ingestion_failure` is empty; `IsolationTest` passes; the deployed API rejects requests without login.

**Known limit:** refunding a split expense does not reduce friends' shares; edit the split by hand.

## 12. Before going public (not in this change)

Token or session login in place of Basic, email verification, password reset, login rate limiting, a self-service
way to connect a mailbox without sharing its password with you, a privacy policy and data protection duties for
other people's bank data, and hosting that is not on free tiers.
