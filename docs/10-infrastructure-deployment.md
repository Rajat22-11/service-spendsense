# Infrastructure and deployment

## Production layout

```mermaid
flowchart LR
    subgraph ext["Schedulers"]
        gha["GitHub Actions"]
        cron["cron-job.org"]
    end
    subgraph render["Render (Singapore, free plan, Docker)"]
        f["email-fetcher-module"]
        p["email-parser-module"]
        l["service-spendsense"]
    end
    subgraph aiven["Aiven (free)"]
        k[["Kafka"]]
        pg[("PostgreSQL")]
    end
    gmail[("Gmail")]
    gha -->|POST /runs| f
    cron -->|health ping| p
    gha -->|health ping| l
    f <-->|IMAP| gmail
    f --> k --> p --> k --> l --> pg
    ui["UI"] -->|HTTPS| l
```

| Service | Provider | Notes |
|---|---|---|
| Three web services | Render free | Stop after 15 minutes without an HTTP request; free instance hours are shared by the workspace |
| Kafka | Aiven free | 5 topics of 2 partitions, 250 KiB/s, retention up to 3 days, no SLA, powers off without activity |
| PostgreSQL | Aiven free | Chosen because Render's free Postgres expires after 30 days |
| Scheduling | GitHub Actions, cron-job.org | See [when things run](01-system-overview.md#when-things-run) |

The free limits are the figures recorded in the repositories; check the providers for current ones.

## Set up from nothing

### 1. Aiven Kafka

1. Create a free Kafka service in the Console and enable SASL authentication.
2. Create the topics, 2 partitions each: `spendsense.raw-emails`, `spendsense.heartbeat`, `spendsense.transactions`,
   `spendsense.parse-failed`. That is 4 of the 5 free topics.
3. Create one user per service with only these permissions:

| User | Read | Write |
|---|---|---|
| fetcher | | `spendsense.raw-emails`, `spendsense.heartbeat` |
| parser | `spendsense.raw-emails`, group `spendsense-email-parser` | `spendsense.transactions`, `spendsense.parse-failed` |
| ledger | `spendsense.transactions`, group `spendsense-ledger` | |

4. Note the **SASL** host and port, and download the **CA certificate** (not the access certificate).

### 2. Aiven PostgreSQL

Create an empty database. The JDBC URL is `jdbc:postgresql://<host>:<port>/<db>?sslmode=require`. Flyway creates the
schema at first start.

### 3. Render

For each repository: New, then Blueprint, then select it. `render.yaml` describes the service and Render asks for the
secrets. Every push to the linked branch deploys.

Deploy order for a new installation: ledger, parser, fetcher. The ledger creates the admin and its mailbox mapping before
any event arrives. Any order is safe, because events wait in Kafka.

The Render deploy does not wait for the GitHub `verify` workflow, so a push with failing tests is still deployed.

### 4. Schedulers

- Fetcher repository: set the secrets `TRIGGER_URL` and `TRIGGER_SECRET`.
- This repository: [keep-alive.yml](../.github/workflows/keep-alive.yml) calls the ledger's `/actuator/health` every
  hour from 06:10 to 00:10 IST, then at 03:10. It holds the service URL, so change it there for another installation. GitHub runs it only from the
  default branch, and disables scheduled workflows in a public repository after 60 days without activity.
- cron-job.org: add a `GET` job for the parser's `/actuator/health`. A cold start is longer than cron-job.org's 30 s
  timeout, so use two calls 5 minutes apart: the first wakes, the second succeeds.

### 5. Verify

```bash
curl https://<ledger>/actuator/health                       # {"status":"UP",...}
curl -i https://<ledger>/api/me                             # 401
curl -u <owner-email> https://<ledger>/api/me               # your profile
curl -u <owner-email> "https://<ledger>/api/transactions?size=5"
curl -u <owner-email> https://<ledger>/api/admin/ingestion-failures
```

## Ledger container

The [Dockerfile](../Dockerfile) builds with Maven and Temurin 21 (tests skipped), then runs the jar on a Temurin 21 JRE
Alpine image as a non-root user. The port is `PORT`, default 8080.

The build stage takes dependencies from Google's mirror of Maven Central, set in a `settings.xml` that the Dockerfile
writes. Maven Central answers `429 Too Many Requests` to the shared addresses of hosted builders.

[render.yaml](../render.yaml) sets `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=50 -XX:+UseSerialGC` for the 512 MB instance,
and `/actuator/health` as the health check. The health check includes the database, so a database outage makes the service
unhealthy.

## Ledger settings

| Variable | Secret | Default | Meaning |
|---|:---:|---|---|
| `DB_URL` | yes | `jdbc:postgresql://localhost:5432/ledger` | add `?sslmode=require` on Aiven |
| `DB_USERNAME` | yes | `service-spendsense` | always set it: `.env.example` and the local compose file use `ledger` |
| `DB_PASSWORD` | yes | empty | |
| `APP_OWNER_EMAIL` | yes | none | first admin; needed while there are no users |
| `APP_OWNER_PASSWORD_HASH` | yes | none | `{bcrypt}...` |
| `APP_OWNER_MAILBOX_ID` | | `primary` | must equal the fetcher's mailbox id |
| `APP_REGISTRATION_ENABLED` | | `false` | sign-up |
| `APP_CORS_ORIGIN` | | none | one browser origin, without a trailing slash |
| `KAFKA_BOOTSTRAP_SERVERS` | yes | `localhost:9092` | |
| `KAFKA_USERNAME`, `KAFKA_PASSWORD`, `KAFKA_CA_CERT` | yes | none | `aiven` profile |
| `KAFKA_SASL_MECHANISM` | | `SCRAM-SHA-256` | `aiven` profile |
| `KAFKA_LISTENER_ENABLED` | | `true` | `false` serves the API without Kafka |
| `SPRING_PROFILES_ACTIVE` | | none | `aiven` turns on SASL over TLS |
| `PORT` | | `8080` | |
| `LOG_LEVEL` | | `INFO` | |

Fixed in [application.yml](../src/main/resources/application.yml):

| Setting | Value |
|---|---|
| `app.topic` | `spendsense.transactions` |
| `app.retry.initial-interval`, `max-interval` | 1 s, 60 s |
| Hikari `maximum-pool-size`, `connection-timeout` | 5, 10 s |
| JDBC `socketTimeout` | 60 s |
| Page size default, maximum | 20, 100 |
| Time zone | `Asia/Kolkata` |

## Kafka connection

All three services use the same `aiven` profile: `SASL_SSL`, `SCRAM-SHA-256`, and the CA certificate as PEM text in
`KAFKA_CA_CERT`, including the `BEGIN` and `END` lines. Without the profile they connect to a plain local broker.

## CI

[`.github/workflows/verify.yml`](../.github/workflows/verify.yml) runs `./mvnw -B verify` on every push and pull request.
Tests use Testcontainers on the runner's Docker.

## Backup and rollback

- Nothing in the repository backs up the database. Events can be replayed only for about 3 days, and users' edits, manual
  rows, friends and settlements cannot be replayed at all. Take regular dumps (`pg_dump`) once the data matters.
- Rollback of the service: redeploy the previous commit in Render. Flyway does not undo migrations.
- Stopping the ledger affects no other service; events wait in Kafka within retention.
