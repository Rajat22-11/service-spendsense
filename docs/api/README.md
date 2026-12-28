# API reference

| Page | Endpoints |
|---|---|
| [Users and sign-up](users.md) | `/api/auth/register`, `/api/me`, `/actuator/health` |
| [Transactions](transactions.md) | `/api/transactions`, import, splits |
| [Friends and settlements](friends.md) | `/api/friends`, `/api/settlements` |
| [Accounts, categories, statements, summary](reference-data.md) | `/api/accounts`, `/api/categories`, `/api/statements`, `/api/summary` |
| [Admin](admin.md) | `/api/admin/**` |

## Conventions

- **Base URL:** `http://localhost:8080` locally.
- **Login:** HTTP Basic on everything except health and sign-up. See
  [authentication](../09-authentication-security.md).
- **Bodies:** `application/json`. Unknown fields are ignored.
- **Money:** responses use strings with 2 decimals, such as `"1200.00"`. Requests should too. At most 12 integer and 2
  decimal digits.
- **Dates:** `2026-12-23`. Months: `2026-12`.
- **Times:** `occurredAt` is written with the `+05:30` offset; `createdAt` is UTC (`Z`).
- **Enums:** upper-case strings. Numbers are not accepted.

## Pagination

Every list takes `page` (from 0) and `size` (default 20; larger than 100 is cut to 100). The order is fixed by the
service, so `sort` is ignored.

```json
{"content": [], "page": {"size": 20, "number": 0, "totalElements": 0, "totalPages": 0}}
```

| List | Order |
|---|---|
| Transactions | `txnDate`, then id, newest first |
| Statements | period, then id, newest first |
| Friend history | date, newest first |
| All others | id, newest first |

## Headers

| Header | Direction | Meaning |
|---|---|---|
| `X-Request-Id` | both | Optional on requests: 8 to 64 letters, digits or hyphens; otherwise the service makes one. Always returned, and on every log line of the request |
| `Retry-After` | response | With 503: seconds to wait (`10`) |

## Errors

Errors are `application/problem+json`:

```json
{
  "status": 400,
  "title": "Bad Request",
  "code": "VALIDATION_FAILED",
  "detail": "Some fields are not valid",
  "instance": "/api/transactions",
  "requestId": "aafc2f31-9915-41a9-8d30-40e685f4a8cc",
  "errors": {"amount": "must be greater than 0", "kind": "must not be null", "txnDate": "must not be null"}
}
```

Decide by `code`, which is stable. `detail` may be reworded. `errors` comes with `VALIDATION_FAILED` and
`INVALID_PARAMETER`; an element of a list is named by position, such as `[1].amount`.

### All codes

| Status | `code` | When | What a client can do |
|---|---|---|---|
| 400 | `VALIDATION_FAILED` | a field is missing or wrong | show `errors` beside the fields |
| 400 | `INVALID_PARAMETER` | a query or path parameter is missing or wrong | show `errors` |
| 400 | `MALFORMED_BODY` | the body is not JSON | fix the client |
| 400 | `BAD_REQUEST` | refused by the server or framework | fix the client |
| 400 | `KIND_DIRECTION_MISMATCH` | for example `INCOME` on a `DEBIT` | show `detail` |
| 400 | `INVALID_STATUS` | status set to `NEW` | show `detail` |
| 400 | `DUPLICATE_SHARE` | one friend twice in a split | show `detail` |
| 400 | `WRONG_CURRENT_PASSWORD` | password change | show `detail` |
| 400 | `INVALID_PASSWORD` | blank or over 72 bytes | show `detail` |
| 401 | `LOGIN_REQUIRED`, `LOGIN_FAILED` | see authentication | go to login |
| 403 | `FORBIDDEN` | not an admin | hide admin pages |
| 404 | `NOT_FOUND` | no such row, or another user's | treat as gone |
| 405 | `METHOD_NOT_ALLOWED` | wrong method | fix the client |
| 406 | `NOT_ACCEPTABLE` | `Accept` excludes JSON | fix the client |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | body is not JSON | fix the client |
| 409 | `STALE_VERSION` | the row changed since it was loaded | reload, repeat the change |
| 409 | `NAME_TAKEN` | category or friend name in use | ask for another |
| 409 | `EMAIL_TAKEN`, `MAILBOX_TAKEN` | already used | ask for another |
| 409 | `BANK_FACT_READ_ONLY` | editing a bank fact | show `detail` |
| 409 | `BANK_ROW_NOT_DELETABLE` | deleting a bank row | offer "ignore" |
| 409 | `ROW_IS_SPLIT` | change conflicts with shares | change the split first |
| 409 | `ROW_HAS_REPAYMENTS` | change conflicts with repayments | remove them first |
| 409 | `NOT_AN_EXPENSE`, `SHARES_EXCEED_AMOUNT` | split rules | show `detail` |
| 409 | `NOT_A_CREDIT`, `REPAYMENT_EXISTS`, `REPAYMENTS_EXCEED_AMOUNT` | settlement rules | show `detail` |
| 409 | `EVENT_STILL_REJECTED` | admin retry failed | show `detail` |
| 409 | `CONFLICT` | another database constraint | show `detail` |
| 500 | `UNEXPECTED_ERROR` | a bug | show `requestId` |
| 503 | `SERVICE_UNAVAILABLE` | database unavailable | stay logged in, retry after `Retry-After` |

While Render is starting a stopped service, it may answer with an HTML page instead of JSON. Treat a non-JSON answer as
503, and allow a long timeout for the first request after a pause.

### Examples of the general errors

```http
GET /api/me                                  (no credentials)
401  WWW-Authenticate: xBasic realm="ledger"
{"detail":"Login is required","instance":"/api/me","status":401,"title":"Unauthorized","code":"LOGIN_REQUIRED","requestId":"e96b75bc-4a88-4224-ba30-daf82a69fc59"}
```

```http
GET /api/transactions?month=13-2026
400
{"detail":"A parameter is missing or not valid","instance":"/api/transactions","status":400,"title":"Bad Request","code":"INVALID_PARAMETER","requestId":"399a4163-1f76-478a-8f82-4eeb46f4f4c6","errors":{"month":"must be a month such as 2026-12"}}
```

```http
POST /api/transactions                       (body: {oops)
400
{"detail":"The body is missing or cannot be read as JSON","instance":"/api/transactions","status":400,"title":"Bad Request","code":"MALFORMED_BODY","requestId":"886c6361-43c6-450b-b44c-c0a604c56896"}
```

```http
DELETE /api/summary
405
{"detail":"This method is not supported here","instance":"/api/summary","status":405,"title":"Method Not Allowed","code":"METHOD_NOT_ALLOWED","requestId":"bbaea256-85e1-41aa-88d9-6b05a194f187"}
```

```http
GET /api/me                                  (database stopped)
503  Retry-After: 10
{"detail":"The service is not available right now; try again shortly","instance":"/api/me","status":503,"title":"Service Unavailable","code":"SERVICE_UNAVAILABLE","requestId":"c75e3fc2-24bd-4b2e-9c65-e534b85d6625"}
```
