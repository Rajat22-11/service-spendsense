# Service architecture

`service-spendsense` is one deployable service with one database. Kafka is the only way events get in; the API never
publishes.

## Stack

| Concern | Choice |
|---|---|
| Language, framework | Java 21, Spring Boot 4.1.0 |
| Web | Spring MVC, Bean Validation, `ProblemDetail` errors |
| Persistence | Spring Data JPA (writes, simple reads), `JdbcClient` SQL (balances, history, summary) |
| Schema | Flyway, `ddl-auto: validate` |
| Database | PostgreSQL |
| Messaging | Spring Kafka consumer |
| Security | Spring Security, stateless HTTP Basic |
| JSON | Jackson 3 |
| Other | Actuator (health only), Lombok (`@Getter` on entities only) |

## Layers

```mermaid
flowchart TB
    http(["HTTP"]) --> log["RequestLogFilter"] --> sec["Spring Security"] --> ctl["Controllers"]
    kafka(["Kafka"]) --> lis["EventListener"] --> imp["EventImporter"]
    ctl --> svc["Services: rules and transactions"]
    imp --> svc
    svc --> repo["Repositories and SQL"]
    ctl -.->|"simple cases"| repo
    repo --> db[("Postgres")]
    err["ApiExceptionHandler, Problems"] -.- ctl
```

- Controllers are thin and pass `CurrentUser.id()` into services.
- Services hold the rules and `@Transactional`.
- Categories and card statements have no service: the controller uses the repository, and the database keeps the one rule
  (unique category names).
- Repositories expose user-scoped finders such as `findByIdAndUserId`.

## Packages (`com.spendsense.ledger`)

Packaged by feature.

| Package | Contents |
|---|---|
| `config` | `SecurityConfig`, `KafkaConfig` (error handler), `JsonConfig` (money format), `AppProperties`, `OwnerBootstrap`, `RequestLogFilter` |
| `common` | `ErrorCode`, `ApiException`, `ApiExceptionHandler`, `Problems`, `FallbackErrorController`, `DatabaseErrors`, `Pages`, `Money` |
| `user` | `User`, `Mailbox`, `UserService`, `CurrentUser`; controllers for sign-up, `/api/me`, admin users and mailboxes |
| `ingest` | `EventListener`, `EventImporter`, `LedgerEvent`, `IngestionFailure` and its admin controller |
| `transaction` | `Transaction`, `TransactionService`, `ImportService`, `TransactionController`, request and response records |
| `account` | Accounts, created by ingestion or users, and their balances |
| `category` | Per-user categories and the default set |
| `friend` | `Friend`, `Split`, `Settlement`, `FriendService`, `FriendController` |
| `statement` | Card statements |
| `summary` | Monthly summary |

```mermaid
flowchart LR
    ingest --> user & transaction & account & statement
    transaction <--> friend
    transaction --> account & category
    summary --> friend
```

- Nothing depends on `ingest`, and only `ingest` (with `config/KafkaConfig`) imports Kafka classes.
- `transaction` and `friend` need each other's tables. `TransactionService` uses the split and settlement repositories,
  and `FriendService` uses `TransactionRepository`. Neither service injects the other, so there is no bean cycle.
- Deleting a user must also delete ingestion failures. `MailboxRepository` does this with a native query, so that `user`
  does not depend on `ingest`.

## Life of a request

1. `RequestLogFilter` takes `X-Request-Id` or makes one, and puts it in the logging context and the response.
2. Spring Security checks the Basic credentials against `users`.
3. The controller binds and validates the body and parameters.
4. A service applies the rules in a transaction, always filtered by the user id.
5. `JsonConfig` writes money as strings. Errors go through `Problems`, so they all have the same fields.
6. `RequestLogFilter` writes one log line.

## Startup

1. Flyway applies `V1__schema.sql`.
2. Hibernate validates the entities against the schema; a mismatch stops the start.
3. `OwnerBootstrap` creates the first admin if there are no users. It is a `SmartInitializingSingleton`, so it runs
   **before** the Kafka listener starts. An `ApplicationRunner` would run after, and the first events of a new
   installation would fail as `UNKNOWN_MAILBOX`.
4. The listener starts, unless `KAFKA_LISTENER_ENABLED=false`.

## Design decisions

| Decision | Reason |
|---|---|
| Multi-user from the start | A later public release needs no schema rewrite |
| HTTP Basic, no sessions or tokens | Simple while only a server-side UI calls the API |
| Plain id fields instead of JPA associations | Fits composite ownership keys and avoids lazy loading |
| Ownership enforced by queries **and** composite foreign keys | A missed filter cannot create a cross-user reference |
| Raw string Kafka deserializer | The payload survives whatever its state, and can be stored and retried |
| Failures in a table, not a dead-letter topic | Visible and retryable through the API, and not limited by retention |
| Bank facts are read-only | The ledger must keep matching what the bank reported |
| Bank rows are ignored, never deleted | A deleted row would come back on replay |
| Optimistic `version` for edits, row lock for money sums | Lost updates and over-allocation are both prevented |
| Money as `NUMERIC(14,2)`, `BigDecimal` and JSON strings | No floating point anywhere |
| Error `code` is stable, `detail` is not | A UI decides by the code |
| No OpenAPI library, mapper library or one-implementation interfaces | Fewer dependencies and layers |

The reasoning in full, including alternatives, is in
[`openspec/changes/archive/2026-12-29-ledger-rebuild/design.md`](../openspec/changes/archive/2026-12-29-ledger-rebuild/design.md).

## Scale assumptions

The service is built for one small instance: a Hikari pool of 5, two consumer threads (one per partition), 512 MB of
memory. Every authenticated request loads the user and verifies a BCrypt hash. There is no cache.
