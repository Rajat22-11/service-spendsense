# Tasks

Order follows section 11 of `docs/ledger-service-brief.md`. Behavior: `specs/`. Schema, API, mapping and packages: `design.md`. Every task leaves `.\mvnw.cmd verify` green. All data in code and tests is fake. Ask before adding anything that is not in the brief or design.md. Docker Desktop must be running from task 1.4 on.

`IsolationTest` and `SecurityTest` grow with each group: an endpoint is not done until both cover it.

## 1. Rename, upgrade, clean up

- [x] 1.1 Upgrade Spring Boot to 4.1.0 and set artifact id and name `service-spendsense`; verify the existing 34 tests pass
- [x] 1.2 Move the code to `com.spendsense.ledger` and rename the main class to `LedgerApplication`; verify the existing tests pass and no `com.finance` remains under `src/`
- [x] 1.3 Remove devtools, `spring-dotenv` and the pgAdmin service, and merge the settings into one `application.yml` with the `DB_*` variables; verify the existing tests pass and `docker compose config` lists only Postgres
- [x] 1.4 Replace `V1` and `V2` with `V1__schema.sql` from design.md; remove H2, `BaseEntity`, the enums, auditing, the old entities, services, controllers, DTOs, exception and tests, keeping `User`, `UserRepository` and `UserService` reduced to the new columns; add the shared Testcontainers Postgres; proven by `LedgerApplicationTest` (Flyway runs, entities validate, context starts)
- [x] 1.5 Make `mvnw` executable in git and add a GitHub Actions workflow running `./mvnw -B verify`; verify the run passes once the branch is pushed

## 2. Users and login

- [x] 2.1 Add `ApiExceptionHandler`, `NotFoundException` and `ConflictException` with `ProblemDetail` for 400, 404 and 409, and the 401 and 403 handlers; proven by `SecurityTest` (401 body format)
- [x] 2.2 Add Basic login against `users` with case-insensitive email, inactive users rejected, health open and CORS from `APP_CORS_ORIGIN`; proven by `SecurityTest` (no login, wrong password, inactive, health, both origins)
- [x] 2.3 Add `AppProperties`, `CurrentUser` and `GET /api/me`; proven by `UserTest` (profile holds no hash) and `SecurityTest` (a sent `userId` has no effect)
- [x] 2.4 Add `Category` and user creation in `UserService` with BCrypt hashing, unique email and the 21 default categories; proven by `UserTest` (hash form, 72-byte limit, duplicate email in another case, own copy of categories)
- [x] 2.5 Add `Mailbox` and `OwnerBootstrap` as a `SmartInitializingSingleton`; proven by `UserTest` (created once, unchanged on a later start, missing value stops startup by name)

## 3. Ingestion, accounts, statements

- [x] 3.1 Add `LedgerEvent` and the parsing and validation part of `EventImporter`; proven by `EventImporterTest` (unknown field ignored, `schemaVersion` 2, unknown enum, nature `INFO`, bad amounts, each missing required field, kind and direction disagree)
- [x] 3.2 Add `IngestionFailure` with the upsert by topic, partition and offset, and NUL removal; proven by `EventImporterTest` (unreadable JSON, null value, NUL character, same record twice gives one failure)
- [x] 3.3 Add owner lookup by mailbox and `Transaction` storage with the kind mapping and `dedupeKey` check; proven by `EventImporterTest` (each nature, exact amount, null counterparty, unknown mailbox, duplicate keeps edits) and `IsolationTest` (same `dedupeKey` stored once for each user)
- [x] 3.4 Add `Account` with find-or-create by digits and the two-way product prefix match; proven by `EventImporterTest` (`PIXEL` and `Pixel Play`, two matching cards, no match, renamed account kept)
- [x] 3.5 Add `CardStatement` storage; proven by `EventImporterTest` (statement creates no transaction, duplicate ignored, total due of 0)
- [x] 3.6 Add the category suggestion for new rows; proven by `EventImporterTest` (same VPA, name fallback, masked VPA, rows not reviewed, another user's rows)
- [x] 3.7 Add the Kafka dependency, consumer settings, `EventListener` and the `KAFKA_LISTENER_ENABLED` switch; proven by `KafkaIngestTest` (end to end, events waiting before the first start, bad record does not block, listener off)
- [x] 3.8 Add `KafkaConfig` with unlimited retry for database outages and 3 attempts for other errors; proven by `KafkaIngestTest` (database paused past 3 attempts then restored loses nothing and saves no failure; an always-failing event is saved as `UNEXPECTED_ERROR`)
- [x] 3.9 Keep private data out of logs (Hibernate SQL error logger, `logServerErrorDetail=false`, content-free `toString`); proven by `KafkaIngestTest` (captured logs of a stored, a rejected and a constraint-violating event hold no name, VPA, digits or payload)

## 4. First run against Aiven

- [x] 4.1 Add the `aiven` profile, `.env.example`, `.env` and `ca.pem` in `.gitignore`, and `scripts/live.ps1` adapted from the parser; verify `git check-ignore .env ca.pem` lists both and the script prints nothing from `.env`
- [x] 4.2 With the owner, create the Aiven Postgres database and the read-only Kafka user, then run `.\scripts\live.ps1 app`; verify one row or statement for each distinct `dedupeKey` on the topic and an empty `ingestion_failure`
- [x] 4.3 Consume the topic a second time from the earliest offset; verify the row counts do not change

## 5. Transaction, category and account APIs

- [x] 5.1 Add `GET /api/transactions` with filters and paging, and `GET /api/transactions/{id}` with `version`; proven by `TransactionApiTest` (each filter, month boundary, invalid month 400, money as strings, page order)
- [x] 5.2 Add `PATCH` for category, note, kind and status with the version check and the kind and direction rule; proven by `TransactionApiTest` (review, status `NEW` 400, missing version 400, stale version 409, credit as expense 400, read-only bank fields 409)
- [x] 5.3 Add manual rows: `POST`, full `PATCH` and `DELETE`; proven by `TransactionApiTest` (starts `REVIEWED`, amount 0 gives 400, all fields editable, deleting a bank row 409)
- [x] 5.4 Add the category endpoints (list, add, rename); proven by `TransactionApiTest` (new category set on a row, duplicate name 409)
- [x] 5.5 Add the account endpoints (list, rename); proven by `TransactionApiTest` (rename and list)
- [x] 5.6 Cover every endpoint of this group with foreign ids in paths and bodies; proven by `IsolationTest`

## 6. Friends, splits, settlements

- [x] 6.1 Add `Friend` with list, add, rename and deactivate; proven by `FriendBalanceTest` (duplicate name 409, deactivated friend keeps the balance)
- [x] 6.2 Add `PUT /api/transactions/{id}/splits` with the row lock, and splits and `myShare` in the transaction detail; proven by `FriendBalanceTest` (replace, clear, full amount, above the amount 409, not an expense 409, friend twice 400)
- [x] 6.3 Reject kind, amount and direction changes that break existing shares; proven by `FriendBalanceTest` (kind of a split row 409, manual amount below the shares 409, deleting a split manual row removes its shares)
- [x] 6.4 Add settlements, by hand and linked, with the row lock, and their deletion; proven by `FriendBalanceTest` (row becomes `REVIEWED`, debit 409, over-linking 409, two requests at once, same friend twice 409, undo, manual row with a settlement not deletable)
- [x] 6.5 Add balances to the friend list and `GET /api/friends/{id}/history`; proven by `FriendBalanceTest` (positive and negative balance, mixed history order)
- [x] 6.6 Cover every endpoint of this group with foreign ids in paths and bodies; proven by `IsolationTest`

## 7. Summary and statements

- [x] 7.1 Add `GET /api/statements`; proven by `SummaryTest` (order, statement changes no total)
- [x] 7.2 Add spent, refunds, net spend and spend by category to `GET /api/summary`; proven by `SummaryTest` (split share, refund, transfer, ignored row, month boundary, category entries add up, invalid month 400)
- [x] 7.3 Add income, the count of `NEW` rows and the total friends owe; proven by `SummaryTest` (settlement not counted as income, row linked to two friends, settlement on a transfer, negative balance left out, empty month)
- [x] 7.4 Cover both endpoints with two users; proven by `IsolationTest`

## 8. Sign-up and admin APIs

- [x] 8.1 Add `POST /api/auth/register`; proven by `SecurityTest` (off by default gives 404) and `SignUpTest` (turned on, role in the body ignored, duplicate email 409)
- [x] 8.2 Add `PUT /api/me/password`; proven by `UserTest` (right and wrong current password)
- [x] 8.3 Add `DELETE /api/me`, removing saved failures of the user's mailboxes; proven by `UserTest` (every table is empty for a fully populated user, another user's data unchanged)
- [x] 8.4 Add the admin user endpoints; proven by `SecurityTest` (403 for a normal user, deactivated user gets 401)
- [x] 8.5 Add the admin mailbox endpoints; proven by `UserTest` (mapping, already mapped 409, removal) and `SecurityTest` (403)
- [x] 8.6 Add the ingestion failure endpoints (list, retry, dismiss); proven by `EventImporterTest` (retry after mapping, retry of a stored event, retry that fails again 409) and `SecurityTest` (403)

## 9. Deployment

- [x] 9.1 Add the Dockerfile and `.dockerignore`; verify `docker build .` succeeds and the container answers `/actuator/health` against the local database
- [ ] 9.2 Add `render.yaml` with the health check path, `JAVA_TOOL_OPTIONS` and every secret as `sync: false`; verify the Blueprint is accepted by Render
- [x] 9.3 Write the README (variables, making the password hash, local run, tests, Aiven rights, adding a user and mailbox, deleting a user, cron job at minutes 10 and 15, known limits); verify the documented commands run as written
- [ ] 9.4 Deploy with the owner and add the cron-job.org ping; verify the deployed API answers 401 without login and health without login

## 10. Errors a UI can act on

- [x] 10.1 Add `ErrorCode`, `ApiException` and `Problems`; use them in `ApiExceptionHandler`, the security entry point and the access-denied handler; replace `NotFoundException`, `ConflictException` and `ResponseStatusException`; proven by `ApiErrorTest` (every code in design.md except the 5xx ones appears with its status, `detail` and `instance`) and `IsolationTest` (foreign and missing rows give the same answer)
- [x] 10.2 Name the field in every 400: body validation, wrong type, unknown enum value, list element, missing or invalid parameter, unreadable JSON; proven by `ApiErrorTest` (`errors` holds the right names and never the value sent)
- [x] 10.3 Map violated unique names to `NAME_TAKEN` and every other constraint to `CONFLICT`; proven by `ApiErrorTest` (friend and category, add and rename; no constraint name in the answer)
- [x] 10.4 Separate `LOGIN_REQUIRED` from `LOGIN_FAILED` and change the challenge to `xBasic`; proven by `SecurityTest` (unknown email, wrong password and inactive user give identical answers apart from the request id)
- [x] 10.5 Move the outage check to `common/DatabaseErrors`, answer 503 with `Retry-After`, also when the outage hits the login, and set the connection timeout to 10 s; proven by `OutageTest` (paused database gives 503 and not 401 or 500, then 200 after it returns) and `KafkaIngestTest` (still green)
- [x] 10.6 Answer errors outside the controllers in the same format; proven by `ApiErrorTest` (unknown path, wrong method, wrong media type, request sent to `/error`)

## 11. Request ids and logs

- [x] 11.1 Add `RequestLogFilter` before the security filters, with the id in the MDC, the response header, the problem body and every log line; proven by `RequestLogTest` (id sent, id missing, unsafe id replaced and not logged, MDC empty afterwards)
- [x] 11.2 Log one line for each request; proven by `RequestLogTest` (route pattern, status, code, user id; 401 covered; no query string or path of an unknown route; health not at `INFO`)
- [x] 11.3 Log the outcome of each event, failed logins, changes to users and mailboxes, the settings at the start, and the own-code location of unexpected errors; proven by `KafkaIngestTest` (stored and already stored) and `RequestLogTest` (the others)
- [x] 11.4 Extend the privacy check to the new lines; proven by `RequestLogTest` and `KafkaIngestTest` (no name, email, VPA, digits, note, payload, password or `Authorization` value, also for 400, 409, 500 and a failed login)

## 12. Ready for the Next.js UI

- [x] 12.1 Extend CORS with the request id header, the exposed headers and the one-hour preflight; proven by `SecurityTest` (preflight; 401 and 409 answers carry the CORS headers; another origin gets none)
- [x] 12.2 Add "Call it from Next.js" to the README: calls from the Next.js server, where to keep the login, the error format with all codes, page format, money strings, `version`, `X-Request-Id`, the timeout for a sleeping service, and `APP_CORS_ORIGIN` for local and deployed use; add the local origin to `.env.example`; verify the example request runs as written with Node against the local service
- [x] 12.3 Run the whole flow over real HTTP from a small throwaway Node script (login, list, review, stale version, split, summary, wrong password); verify each answer matches the README

## 13. Final check

- [ ] 13.1 Verify the brief's "Done" list on the deployed service: all tests pass, one row per retained `dedupeKey`, a replay adds nothing, `ingestion_failure` is empty, `IsolationTest` passes, and requests without login are rejected with code `LOGIN_REQUIRED`
