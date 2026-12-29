# service-spendsense

A small multi-user ledger. It reads parsed bank events from Kafka, stores them in Postgres, and serves an API to review
them, split expenses with friends and see a monthly summary. The UI is a separate Next.js project.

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
`application/problem+json` with a `code`, see [Errors](#errors). Lists take `page` and `size` (at most 100), newest first.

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
| `POST /api/transactions/import` | add up to 5000 earlier rows; safe to repeat |
| `GET, POST /api/accounts`, `PATCH /api/accounts/{id}` | list with balance, add, rename, set the opening balance |
| `GET, POST /api/categories`, `PATCH /api/categories/{id}` | list, add, rename |
| `GET /api/statements` | card statements |
| `GET /api/summary?month=2026-12` | spent, refunds, income, invested, categories, what friends owe |
| `GET /api/admin/users`, `PATCH /api/admin/users/{id}` | list, activate, deactivate |
| `GET, POST /api/admin/mailboxes`, `DELETE /api/admin/mailboxes/{id}` | map a mailbox to a user |
| `GET /api/admin/ingestion-failures`, `DELETE .../{id}`, `POST .../{id}/retry` | events that could not be stored |

`PATCH /api/transactions/{id}` must send the `version` it was based on. A stale version gives 409: load the row again.

A list is a page: `{"content": [...], "page": {"size": 20, "number": 0, "totalElements": 57, "totalPages": 3}}`. The
first page is number 0.

### Errors

```json
{
  "status": 409,
  "title": "Conflict",
  "code": "STALE_VERSION",
  "detail": "Changed since it was loaded; load it again",
  "instance": "/api/transactions/12",
  "requestId": "0b6c1c1e-6f0e-4d8e-9a53-0c3c5a1f2b77"
}
```

Decide by `code`, which stays the same. `detail` can be shown to the user, but its wording may change.
`VALIDATION_FAILED` and `INVALID_PARAMETER` also have `errors`, such as `{"amount": "must be greater than 0"}`. An element
of a list is named by its position: `[1].amount`.

| Status | `code` | What the UI can do |
|---|---|---|
| 400 | `VALIDATION_FAILED`, `INVALID_PARAMETER` | show each reason next to its field |
| 400 | `KIND_DIRECTION_MISMATCH`, `INVALID_STATUS`, `DUPLICATE_SHARE`, `WRONG_CURRENT_PASSWORD`, `INVALID_PASSWORD` | show `detail` in the form |
| 400 | `MALFORMED_BODY`, `BAD_REQUEST` | a bug in the UI |
| 401 | `LOGIN_REQUIRED`, `LOGIN_FAILED` | go to the login page |
| 403 | `FORBIDDEN` | hide the admin pages |
| 404 | `NOT_FOUND` | the row is gone, or belongs to somebody else |
| 405, 406, 415 | `METHOD_NOT_ALLOWED`, `NOT_ACCEPTABLE`, `UNSUPPORTED_MEDIA_TYPE` | a bug in the UI |
| 409 | `STALE_VERSION` | load the row again, then let the user repeat the change |
| 409 | `NAME_TAKEN`, `EMAIL_TAKEN`, `MAILBOX_TAKEN` | ask for another value |
| 409 | `BANK_FACT_READ_ONLY`, `BANK_ROW_NOT_DELETABLE`, `ROW_IS_SPLIT`, `ROW_HAS_REPAYMENTS` | show `detail`; it says what to change first |
| 409 | `NOT_AN_EXPENSE`, `SHARES_EXCEED_AMOUNT`, `NOT_A_CREDIT`, `REPAYMENT_EXISTS`, `REPAYMENTS_EXCEED_AMOUNT` | show `detail` in the form |
| 409 | `EVENT_STILL_REJECTED`, `CONFLICT` | show `detail` |
| 500 | `UNEXPECTED_ERROR` | show `requestId`, which finds the log line |
| 503 | `SERVICE_UNAVAILABLE` | keep the user logged in and try again after `Retry-After` seconds |

## Call it from Next.js

Call the API from the Next.js server (server components, route handlers, server actions), not from the browser. After a
successful `GET /api/me`, keep the email and password in an encrypted `httpOnly`, `secure`, `sameSite` cookie, for
example with `iron-session`. Browser scripts then never see the password.

```js
// lib/ledger.mjs, for the server only
const BASE = process.env.LEDGER_URL ?? 'http://localhost:8080';

export class LedgerError extends Error {
  constructor(problem) {
    super(problem.detail);
    this.status = problem.status;
    this.code = problem.code;
    this.fields = problem.errors ?? {};
    this.requestId = problem.requestId;
  }
}

export async function ledger(login, path, { method = 'GET', body } = {}) {
  const response = await fetch(BASE + path, {
    method,
    headers: {
      Authorization: 'Basic ' + Buffer.from(`${login.email}:${login.password}`).toString('base64'),
      'X-Request-Id': crypto.randomUUID(),
      ...(body !== undefined && { 'Content-Type': 'application/json' }),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
    cache: 'no-store',
    // A sleeping service on Render needs a minute or more to start.
    signal: AbortSignal.timeout(180_000),
  });
  if (response.status === 204) return null;
  const type = response.headers.get('content-type') ?? '';
  // Render answers in HTML while the service is starting.
  if (!type.includes('json')) {
    throw new LedgerError({ status: 503, code: 'SERVICE_UNAVAILABLE', detail: 'The service is starting' });
  }
  const data = await response.json();
  if (!response.ok) throw new LedgerError(data);
  return data;
}
```

- **Never cache answers between users.** That is why the example has `cache: 'no-store'`.
- **Money stays a string.** Do not calculate with `Number`. The API already returns sums, shares and balances.
- **Send back `version`** from the loaded row with each `PATCH /api/transactions/{id}`.
- **The first request after a pause is slow**, because Render has stopped the service. Show a "waking up" message, and check
  that your Next.js host allows a server request to take that long.
- **`X-Request-Id`** is optional: 8 to 64 letters, digits or hyphens. The same id is in the answer, in `requestId` and on
  every log line of the request.

`APP_CORS_ORIGIN` is only needed for calls straight from the browser. It holds one origin without a slash at the end:
`http://localhost:3000` in the local `.env`, the address of the UI on Render.

## Logs

```text
request method=PATCH route=/api/transactions/{id} status=409 code=STALE_VERSION ms=38 userId=1
event outcome=STORED type=TRANSACTION topic=spendsense.transactions partition=0 offset=41
event not stored topic=spendsense.transactions partition=0 offset=42 reason=UNKNOWN_MAILBOX
```

Each request gives one line, and so does each event (`STORED`, `DUPLICATE` or not stored). An unexpected error adds a line
with its type and the place in the code. The request id is in brackets before the class name. Names, emails, VPAs, account
digits, payloads and passwords are never logged. `LOG_LEVEL=DEBUG` is for local use only: libraries then log what they
like, including values.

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

**Keep-alive.** Render stops a free service after 15 minutes without a request, and a stopped service consumes nothing.
[keep-alive.yml](.github/workflows/keep-alive.yml) is a GitHub Actions schedule that calls `/actuator/health` every
hour from 06:10 to 00:10 IST, then at 03:10. Put your own service URL in it. GitHub can start a scheduled run late.

Kafka keeps events for about 3 days. If the service is down longer, events are lost to the ledger until the fetcher sends
the mails again.

## Known limits

- A refund of a split expense does not reduce friends' shares. Edit the split by hand.
- A UPI payment to yourself or to your card arrives as an expense. Change its kind to `TRANSFER` in review.
- Only HDFC mails are parsed. Another bank needs new fetcher filters and parser classes.
- Not ready for the public: section 12 of the brief lists what is missing.
