# Proposal

## Why

The email parser publishes structured bank events to `spendsense.transactions`, but nothing stores them, and the topic keeps them for only about three days. `Personal-Finance-Backend` cannot take the job as it stands: every endpoint is open, the user id comes from the request, and most of its tables have no code. This change rebuilds it as `service-spendsense`, a small multi-user ledger that stores the events and serves APIs to review them and split expenses with friends.

Source of truth: `docs/ledger-service-brief.md`.

## What Changes

- **BREAKING** Rename the project to `service-spendsense`, base package `com.spendsense.ledger`, and upgrade Spring Boot 4.0.2 to 4.1.0.
- **BREAKING** Require login (HTTP Basic) on everything except health and sign-up. Every query is scoped to the logged-in user.
- **BREAKING** Replace the database schema with a new `V1`. The old database is discarded, not migrated.
- Consume parsed events from Kafka into Postgres exactly once per user and `dedupeKey`. Events that cannot be stored are kept in `ingestion_failure` and can be retried.
- Create accounts from events; give every user their own copy of the default categories.
- Review bank rows, enter cash rows by hand, and suggest a category from earlier reviewed rows.
- Split expenses with friends, record repayments and show balances.
- Store card statements and serve a monthly summary.
- Prepare the API for a Next.js UI: a stable reason code and field names in every error, 503 instead of a false 401 when the database is down, and headers a browser can read.
- Log every request and every event with an id to follow, and without private data.
- Add sign-up (off by default), admin APIs, Docker, Render, GitHub Actions and a README.

### Removed

- The `userId` request parameter and the open endpoints of `UserController`.
- `BaseEntity`, all current enums, `ResourceNotFoundException`, `@EnableJpaAuditing`, soft delete.
- Migrations `V1` and `V2`, including all sample data, and with them the unused budget, goal, recurring, tag and notification tables.
- H2, `spring-dotenv`, devtools and the pgAdmin service.
- All current tests, per-controller try/catch, and hand-built mapping in controllers.

Kept and reworked: `User`, `UserRepository`, `UserService`.

### Scope

In: users and login, mailbox ownership, ingestion, accounts, categories, bank and manual transactions, review, friend splits, settlements, card statements, monthly summary, Docker, Render, README.

### Non-goals

- The UI itself (a separate Next.js project), budgets, goals, reminders, other banks.
- Email verification, password reset, token login, login rate limiting.
- Friends with their own logins.
- Changes to the fetcher or the parser.
- Reducing friends' shares automatically when a split expense is refunded.

## Capabilities

### New Capabilities

- `users-auth`: accounts of people, login, roles, sign-up, isolation between users, and what must never be logged.
- `event-ingestion`: consuming parsed events, finding the owner, deduplication, and saved failures.
- `transactions`: listing and reviewing bank rows, entering manual rows, and suggested categories.
- `accounts-categories`: accounts created from events, and per-user categories.
- `friend-splits`: friends, shares of expenses, settlements and balances.
- `summary-statements`: card statements and the monthly summary.
- `api-support`: error format and reason codes, browser access, request ids and logs.

### Modified Capabilities

None.

## Impact

- Code: everything under `src/` is replaced.
- API: all existing endpoints change or disappear. No known client uses them.
- Database: needs an empty Postgres database (Aiven when deployed, Docker locally). Tests need Docker.
- Kafka: reads `spendsense.transactions` with group `spendsense-ledger`. Needs its own Aiven user with read access only.
- Build: adds Spring Kafka and Testcontainers; removes H2, devtools and `spring-dotenv`.
- Operations: a new Render service and a cron-job.org ping. The GitHub repository must be renamed by its owner.
- Urgency: events older than the topic's retention are lost to the ledger, so ingestion runs against Aiven before the APIs are built.
