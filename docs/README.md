# SpendSense documentation

SpendSense turns bank alert mails into a personal ledger. Three services do the work, connected by Kafka. This folder
documents the whole pipeline, with `service-spendsense` (the ledger and its API) in the most detail.

```text
mailbox -> email-fetcher-module -> email-parser-module -> service-spendsense -> Postgres
                                                                  ^
                                                             REST API -> UI
```

## Contents

| Document | What it covers |
|---|---|
| [System overview](01-system-overview.md) | The three services, the Kafka topics, the path of one mail from inbox to API |
| [Email fetcher](02-email-fetcher.md) | Reading the mailbox, filter rules, publishing, its HTTP endpoints |
| [Email parser](03-email-parser.md) | Parsing rules, outcomes, derived fields, failure handling |
| [Message contracts](04-message-contracts.md) | Every Kafka message, field by field, with examples |
| [Service architecture](05-service-architecture.md) | Packages, layers, request and event flow, design decisions |
| [Data model](06-data-model.md) | Tables, constraints, ownership, enums |
| [Event ingestion](07-event-ingestion.md) | Consuming events, deduplication, failures, retries |
| [Business rules](08-business-rules.md) | Review, categories, accounts, splits, settlements, summary |
| [Authentication and security](09-authentication-security.md) | Login, roles, isolation, CORS, logging rules |
| [API reference](api/README.md) | Every endpoint with request and response examples, and every error code |
| [Infrastructure and deployment](10-infrastructure-deployment.md) | Aiven, Render, schedulers, Docker, CI, all settings |
| [Operations](11-operations.md) | Logs, runbooks, troubleshooting |
| [Development](12-development.md) | Local setup, tests, how to extend |
| [Known limits](13-known-limits.md) | Behaviour to be aware of before relying on the system |

## Where to start

- **Building a UI:** [API reference](api/README.md), then [Business rules](08-business-rules.md).
- **Changing the service:** [Service architecture](05-service-architecture.md), [Data model](06-data-model.md),
  [Development](12-development.md).
- **Running it:** [Infrastructure and deployment](10-infrastructure-deployment.md), then [Operations](11-operations.md).
- **A transaction is missing:** [Operations: a mail did not become a row](11-operations.md#a-mail-did-not-become-a-row).

## About these documents

- They describe the code in the working tree as of 2026-12-28.
- API examples are real responses from the service, run locally against throwaway Postgres and Kafka with fake data.
  Fetcher and parser examples are taken from their source code and test fixtures.
- [ledger-service-brief.md](ledger-service-brief.md) is the original requirements brief. It is kept as history. Where it
  differs from these documents (for example the package name `com.finance.app`), these documents are current. Design
  decisions taken later are in [`openspec/changes/`](../openspec/changes/).
- The fetcher and parser live in their own repositories. Check them when their behaviour matters, because this folder
  does not change when they do.
