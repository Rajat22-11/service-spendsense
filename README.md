# service-spendsense

A small multi-user ledger. It reads parsed bank events from Kafka, stores them in Postgres, and serves an API to review
them, split expenses with friends and see a monthly summary. There is no UI yet.

```text
email-fetcher-module -> email-parser-module -> [spendsense.transactions] -> service-spendsense -> Postgres
                                                                                  ^
                                                                            REST API (login)
```

Java 21, Spring Boot 4.1, Postgres, Flyway, Kafka. The requirements are in
[docs/ledger-service-brief.md](docs/ledger-service-brief.md), the design in [openspec/](openspec/).

## Run it locally

You need Java 21 and Docker.

1. Copy `.env.example` to `.env`. Set `DB_PASSWORD` to any value.
2. Make the hash of your own password. The command asks for the password and prints `owner:` and the hash:

   ```powershell
   docker run --rm -it httpd:2.4-alpine htpasswd -nBC 10 owner
   ```

   Put `{bcrypt}` and the part after `owner:` into `APP_OWNER_PASSWORD_HASH`, inside single quotes.
3. Start the database and the service:

   ```powershell
   docker compose --env-file .env -f infrastructure/docker/postgres/docker-compose.yml up -d
   .\scripts\live.ps1 -NoKafka     # the API only
   .\scripts\live.ps1              # also consumes events
   ```

4. Check that it works. `curl` asks for your password:

   ```powershell
   curl.exe http://localhost:8080/actuator/health
   curl.exe -u owner@example.com http://localhost:8080/api/me
   ```

The first start creates an admin from `APP_OWNER_EMAIL` and `APP_OWNER_PASSWORD_HASH`. Later starts ignore both, so change
the password with `PUT /api/me/password`.

## Test

```powershell
.\mvnw.cmd verify
```

The tests start their own Postgres and Kafka. Docker must be running.

## Settings

| Variable | Meaning | Default |
|---|---|---|
| `DB_URL` | JDBC URL; add `?sslmode=require` on Aiven | local database `ledger` |
| `DB_USERNAME`, `DB_PASSWORD` | database login | `ledger`, none |
| `APP_OWNER_EMAIL`, `APP_OWNER_PASSWORD_HASH` | first admin; required while there are no users | none |
| `APP_OWNER_MAILBOX_ID` | the admin's mailbox id in the fetcher | `primary` |
| `APP_REGISTRATION_ENABLED` | allow sign-up | `false` |
| `APP_CORS_ORIGIN` | the one browser origin that may call the API | none |
| `KAFKA_BOOTSTRAP_SERVERS`, `KAFKA_USERNAME`, `KAFKA_PASSWORD`, `KAFKA_CA_CERT` | as in the parser | local broker |
| `KAFKA_LISTENER_ENABLED` | `false` serves the API without Kafka | `true` |
| `SPRING_PROFILES_ACTIVE` | `aiven` turns on SASL and TLS for Kafka | none |
| `PORT`, `LOG_LEVEL` | web port, log level | `8080`, `INFO` |

## API

HTTP Basic login on everything except `/actuator/health` and sign-up. Money is a string such as `"1234.10"`. Errors are
`application/problem+json`. Lists take `page` and `size` (at most 100), newest first.

| Method and path | Use |
|---|---|
| `POST /api/auth/register` | sign up; 404 when turned off |
| `GET, DELETE /api/me` | profile; delete the account and all its data |
| `PUT /api/me/password` | `currentPassword`, `newPassword` |
| `GET /api/transactions` | filter by `month`, `status`, `kind`, `accountId`, `categoryId` |
| `POST /api/transactions` | add a cash row |
| `GET, PATCH, DELETE /api/transactions/{id}` | show, review, delete (manual rows only) |
| `PUT /api/transactions/{id}/splits` | `[{"friendId": 1, "amount": "300.00"}]`; an empty list clears |
| `GET, POST /api/friends`, `PATCH /api/friends/{id}` | friends with balances |
| `GET /api/friends/{id}/history` | shares and repayments |
| `POST /api/settlements`, `DELETE /api/settlements/{id}` | record or undo a repayment |
| `GET /api/accounts`, `PATCH /api/accounts/{id}` | list, rename |
| `GET, POST /api/categories`, `PATCH /api/categories/{id}` | list, add, rename |
| `GET /api/statements` | card statements |
| `GET /api/summary?month=2026-12` | spent, refunds, income, categories, what friends owe |
| `GET /api/admin/users`, `PATCH /api/admin/users/{id}` | list, activate, deactivate |
| `GET, POST /api/admin/mailboxes`, `DELETE /api/admin/mailboxes/{id}` | map a mailbox to a user |
| `GET /api/admin/ingestion-failures`, `DELETE .../{id}`, `POST .../{id}/retry` | events that could not be stored |

`PATCH /api/transactions/{id}` must send the `version` it was based on. A stale version gives 409: load the row again.

## Add a user

1. Turn on `APP_REGISTRATION_ENABLED`, let them sign up, and turn it off again.
2. Give their mailbox its own `id` in the fetcher's `fetcher.mailboxes` list.
3. As admin, map that id: `POST /api/admin/mailboxes` with `{"userId": 2, "mailboxId": "second"}`.

Events that arrived before step 3 are saved as `UNKNOWN_MAILBOX` failures. Retry them after the mapping.

Two users must not forward into one mailbox: their events could not be told apart.

Before a user deletes their account, stop fetching their mailbox. Events that arrive later are saved as failures with
their data, and an admin has to delete them.

## Deploy

**Aiven.** Create an empty Postgres database, and a Kafka user that may read topic `spendsense.transactions` and group
`spendsense-ledger`, and nothing else.

**Render.** Create a Blueprint from this repository. `render.yaml` asks for the secrets. Every push to the linked branch
deploys.

**cron-job.org.** Render stops a free service after 15 minutes without a request, and a stopped service consumes nothing.
Add a job that calls `https://<your-service>.onrender.com/actuator/health` at minutes 10 and 15 of every hour, a few
minutes after the parser's. The first call wakes the service, the second finds it running.

Kafka keeps events for about 3 days. If the service is down longer, events are lost to the ledger until the fetcher sends
the mails again.

## Known limits

- A refund of a split expense does not reduce friends' shares. Edit the split by hand.
- A UPI payment to yourself or to your card arrives as an expense. Change its kind to `TRANSFER` in review.
- Only HDFC mails are parsed. Another bank needs new fetcher filters and parser classes.
- Not ready for the public: section 12 of the brief lists what is missing.
