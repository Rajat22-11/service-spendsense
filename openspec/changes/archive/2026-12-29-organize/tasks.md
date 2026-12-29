# Tasks

## 1. Shared helpers

- [x] 1.1 Use `NestedExceptionUtils.getMostSpecificCause` in `Problems.report`, `KafkaConfig` and `EventListener.accept` and remove the hand-written loops; verify with `ApiErrorTest`, `OutageTest` and `KafkaIngestTest`
- [x] 1.2 Add `common/Pages` and use it in the account, category, statement, ingestion failure, transaction and user listings; verify that a test sends an unknown `sort` to a listing and still gets 200 in the fixed order (add it if missing)
- [x] 1.3 Add `common/Money.sum` and use it in `SplitRepository`, `TransactionService` and `FriendService`; verify with `TransactionApiTest` and `FriendBalanceTest`

## 2. Removals

- [x] 2.1 Delete `config/StartupLog` and its test in `RequestLogTest`; verify `RequestLogTest` passes and no reference to `StartupLog` is left in `src`
- [x] 2.2 Delete `ProblemCorsProcessor` and the `corsFilter` bean from `SecurityConfig`; update `SecurityTest` so another origin gets 403 without CORS headers and the configured origin keeps its preflight headers, and verify the request log line for the refused request has `code=FORBIDDEN`
- [x] 2.3 Remove `StartupLog` and the `CorsProcessor` sentence from `openspec/changes/ledger-rebuild/design.md`; verify `openspec validate --all --strict` passes

## 3. Check

- [x] 3.1 Run `mvnw verify` and verify that every test passes
