# Operations

## Logs of the ledger

```text
request method=PATCH route=/api/transactions/{id} status=409 code=STALE_VERSION ms=38 userId=1
event outcome=STORED type=TRANSACTION topic=spendsense.transactions partition=0 offset=41
event outcome=DUPLICATE type=TRANSACTION topic=spendsense.transactions partition=0 offset=43
event not stored topic=spendsense.transactions partition=0 offset=42 reason=UNKNOWN_MAILBOX
event failed topic=spendsense.transactions partition=0 offset=44 attempt=1 error=ConnectException
request failed code=SERVICE_UNAVAILABLE error=... cause=ConnectException at=...
login failed
```

| Line | Level | Notes |
|---|---|---|
| `request ...` | `INFO`; `ERROR` for 5xx; `DEBUG` for health | route is the pattern, never the path; `none` when refused before routing |
| `event ...` | `INFO`; `WARN` when not stored or retried | |
| `request failed ...` | `ERROR` | types and the code location, never messages |
| `user created/changed/deleted`, `mailbox mapped/unmapped`, `password changed` | `INFO` | ids only |

The request id is in brackets on each line. Given a `requestId` from an error answer, search for it.

## A mail did not become a row

Follow the pipeline from the start.

| Step | Check | If it failed |
|---|---|---|
| 1. Fetcher ran | GitHub Actions history | run the workflow by hand |
| 2. Mail was selected | Does it have the `Published` label? | adjust the [filter rules](02-email-fetcher.md#filter-rules) |
| 3. Parser ran | Parser health; cron-job.org history | open the health URL to wake it |
| 4. Mail was parsed | Parser log for the `messageId`; `spendsense.parse-failed` | add or adjust a [rule](03-email-parser.md#rules), then replay |
| 5. Ledger ran | Ledger log for `event` lines | wake it |
| 6. Event was stored | `GET /api/admin/ingestion-failures` | see below |
| 7. Row is hidden | Filter by month or status; it may be `DUPLICATE` | |

## Handle ingestion failures

| `reason` | Cause | Fix |
|---|---|---|
| `UNKNOWN_MAILBOX` | No mapping for `mailboxId` | [Map the mailbox](api/admin.md#mailbox-mappings), then retry |
| `INVALID_EVENT` | The event breaks the [contract](04-message-contracts.md#what-the-ledger-reads) | Fix the parser. Retry only helps if the ledger changed, since the payload stays the same; otherwise dismiss and replay the mail |
| `UNEXPECTED_ERROR` | Bug or unusual data | Fix the service, deploy, retry |

```bash
curl -u <admin> https://<ledger>/api/admin/ingestion-failures
curl -u <admin> -X POST https://<ledger>/api/admin/ingestion-failures/2/retry
curl -u <admin> -X DELETE https://<ledger>/api/admin/ingestion-failures/3
```

## Replay mails

Two kinds of replay:

- **Events still on Kafka** (about 3 days): stop the ledger and reset the offsets of group `spendsense-ledger`. Stored rows
  are skipped as duplicates. This needs Kafka admin rights.
- **Older mails:** in Gmail remove the `Published` label from them, raise the fetcher's `MAIL_LOOKBACK_DAYS` to reach back
  far enough, and trigger one run. Then set the value back. The whole pipeline runs again, and deduplication keeps stored
  rows unchanged.

## Add a user

1. Set `APP_REGISTRATION_ENABLED=true`, let them sign up, set it back to `false`.
2. Add their mailbox to the fetcher's `fetcher.mailboxes` with its own `id` and credentials.
3. As admin: `POST /api/admin/mailboxes` with `{"userId": 2, "mailboxId": "second"}`.
4. Retry any `UNKNOWN_MAILBOX` failures that arrived in between.

Two users must not forward into one mailbox: their events cannot be told apart. The fetcher holds each user's mailbox
password, so the user must trust the operator.

## Remove a user

1. Remove their mailbox from the fetcher.
2. Let events in flight arrive.
3. They call `DELETE /api/me`. To only block access, use `PATCH /api/admin/users/{id}` with `{"active": false}`.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| Start fails: `... must be set, because there are no users yet` | Set the three `APP_OWNER_*` variables |
| Start fails: `APP_OWNER_PASSWORD_HASH must start with {bcrypt}` | Add the prefix; keep the value in single quotes so `$` survives |
| Start fails on schema validation | Entities and schema differ; add a migration |
| Flyway checksum error | An applied migration was edited; restore it |
| `PKIX path building failed` | `KAFKA_CA_CERT` is not the project CA certificate |
| `TopicAuthorizationException` or group authorization error | Missing ACL; check names letter by letter |
| Login fails for the admin after changing `APP_OWNER_PASSWORD_HASH` | The variable only creates the first user. Use `PUT /api/me/password`, or update the hash in the database |
| 503 on every request | Database unreachable or powered off |
| Requests hang about a minute before failing | The database connection stalled; see [known limits](13-known-limits.md) |
| First request is very slow or returns HTML | Render is starting the service |
| Nothing is consumed | Service asleep, `KAFKA_LISTENER_ENABLED=false`, or Kafka powered off |
| Browser gets 403 `Invalid CORS request` | `APP_CORS_ORIGIN` does not equal the page's origin |
| `KAFKA` idle cluster powered off | Power it on in the Aiven Console; check that the fetcher's heartbeat runs |
