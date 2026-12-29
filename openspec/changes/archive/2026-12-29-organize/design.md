# Design

## Context

See proposal.md for the motivation. The service is organized by feature under `com.spendsense.ledger`. Before this change `mvnw verify` ran 168 tests with no failures. Nothing from `ledger-rebuild` is committed yet, so this work lands in the same working tree.

## Goals / Non-Goals

**Goals:**
- Less repeated code, with the same results for every request and event.
- The two removals listed in the proposal.

**Non-Goals:**
- Breaking the dependency cycle between `transaction` and `friend`.
- Changing error codes, database tables or configuration.

## Decisions

| Topic | Decision | Alternative rejected |
|---|---|---|
| Root cause | `NestedExceptionUtils.getMostSpecificCause` from `spring-core` in `Problems`, `KafkaConfig` and `EventListener` | An own helper: Spring already has this one |
| Loops that stay | `DatabaseErrors`, `ApiExceptionHandler.constraint` and `Problems.placeOf` look at every cause, not only the last, so they stay | Forcing them through a shared walker |
| Paging | `common/Pages` with two methods: page number and size only, and page number, size and a fixed sort. Both drop the sort sent by the client, as today | Configuring Spring to ignore `sort`, which would hide the rule from the reader |
| Money | `common/Money.sum` over a stream of `BigDecimal`, starting at zero | A method on each response record |
| Refused origin | Delete `ProblemCorsProcessor` and the `corsFilter` bean. `http.cors(...)` then uses the `corsConfigurationSource` bean with Spring's default processor | Keeping it for tools such as curl |
| Startup line | Delete `StartupLog`. Spring Boot still logs that the application started | Moving the line elsewhere |

## Risks / Trade-offs

- [A wrong `APP_CORS_ORIGIN` or listener setting is harder to see without the startup line] → The request line shows `status=403 code=FORBIDDEN` for a refused origin, and the listener logs its assigned partitions.
- [A client that reads `code` from a refused-origin answer stops getting it] → No browser can read it, and the only client is the planned Next.js UI.
- [Both spec changes target requirements that exist only in the unarchived `ledger-rebuild`] → Archive `ledger-rebuild` first. Its `design.md` is corrected as part of this change.
