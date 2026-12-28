# Email fetcher (`email-fetcher-module`)

Reads one or more IMAP mailboxes, selects mails by configured rules and publishes each match to Kafka. It does not
interpret the mail. It has no database.

## Code layout (`org.example`)

| Part | Role |
|---|---|
| `controller/HealthController` | `GET /healthz`, `POST /runs` |
| `schedule/PollScheduler` | Optional in-process cron, off by default |
| `orchestration/FetchOrchestrator` | The one place that sequences a run: heartbeat, fetch, filter, publish, label |
| `mail/MailProvider`, `mail/imap/ImapMailProvider` | IMAP access. A new provider type is a new `MailProvider` bean |
| `mail/imap/MimeBodyExtractor` | Plain text from a MIME message, derived from the HTML if there is no text part |
| `filter/FilterChain` | First matching rule wins |
| `publish/RawEmailMapper`, `KafkaRawEmailPublisher` | Builds the `RawEmail`, sends it and waits for the acknowledgement |
| `config/*` | Typed `fetcher.*` settings. Invalid settings stop the startup |

## One run

```mermaid
flowchart TD
    start(["run()"]) --> beat["send heartbeat"]
    beat --> box["for each mailbox"]
    box --> connect["connect (up to 3 attempts, backoff 2 s, doubling)"]
    connect --> search["search each folder: received since (today - lookback days), not labelled Published"]
    search --> each["for each mail"]
    each --> match{"a filter matches?"}
    match -->|no| each
    match -->|yes| publish["publish and wait for ack"]
    publish --> label["add the Published label"]
    label --> each
```

- `run()` is `synchronized`: a scheduled run and an HTTP trigger never overlap.
- A failing mailbox does not stop the others.
- A failing publish stops that mailbox's run, because the broker is the problem. The next run tries again.
- A failing single mail is counted as `failed` and skipped.
- A failed authentication is not retried, to avoid locking the account.
- Reading a body does not mark the mail as read (`mail.imaps.peek`).

## Filter rules

Rules are under `fetcher.mailboxes[].filters` in `application.yml`. Every non-empty criterion must match; within one
criterion any value is enough. `from` and `from-domains` count as one criterion. Headers are checked first, so the body
of an unrelated mail is never downloaded.

The rules shipped:

| Filter id | Sender | Keywords (any) | Excluded | Tags |
|---|---|---|---|---|
| `hdfc-pixel-card` | `alerts@hdfcbank.net`, `alerts@hdfcbank.bank.in` | `Pixel Play Credit Card`, `Pixel Credit Card` | none | `bank=HDFC`, `instrument=credit-card`, `card=PIXEL` |
| `hdfc-alerts` | same | `debited`, `credited`, `received a credit`, `withdrawn`, `UPI txn` | `your otp` | `bank=HDFC` |

Order matters: the specific card rule is above the general one.

## Mailbox identity

Each mailbox has an `id` (shipped value: `primary`). It travels with every message as `mailboxId`, and the ledger uses it
to decide which user owns the event. Changing an id in the fetcher requires the matching
[mailbox mapping](api/admin.md#mailbox-mappings) in the ledger.

## Publishing

- Topic: `filter.topic`, else `fetcher.publishing.topic-default` (`spendsense.raw-emails`).
- Key: the mail's `Message-ID`, or `generated-<sha256>` of folder, sender, subject and time when the header is absent.
- Producer: `acks=all`, idempotence on, gzip. The run waits up to 90 s for the acknowledgement.
- Bodies are cut to 200000 UTF-8 bytes; `truncated` then says so. HTML is not sent (`include-html: false`).

## Heartbeat

Every run first publishes an empty record to `spendsense.heartbeat`, with header `message-type: heartbeat`, so that
Aiven does not power off the idle free cluster. Consumers must not process it. A failed heartbeat does not stop the mails,
but the run is reported as failed.

## HTTP API

### `GET /healthz`

No authentication.

```http
200 OK
{"status":"ok"}
```

It reports only that the process answers. It does not check the mailbox or Kafka.

### `POST /runs`

Runs one fetch and answers when it is finished.

```bash
curl -X POST https://<fetcher>/runs -H "X-Trigger-Secret: <TRIGGER_SECRET>"
```

`200 OK` when the heartbeat and every mailbox succeeded (values illustrative):

```json
{
  "status": "ok",
  "heartbeat": "SENT",
  "published": 2,
  "mailboxes": [
    {"id": "primary", "candidates": 5, "published": 2, "failed": 0, "error": null}
  ]
}
```

`500` with the same shape and `"status": "error"` when the heartbeat failed, a mail failed or a mailbox stopped early.
`error` then says why the mailbox stopped.

| Status | Body | Meaning |
|---|---|---|
| `401` | `{"error":"invalid trigger secret"}` | Header missing or wrong. Compared in constant time |
| `503` | `{"error":"TRIGGER_SECRET is not configured"}` | The service has no secret set |
| `500` | `{"status":"error"}` | The run threw |

`candidates` counts the mails the search returned; the difference to `published` is mails no rule matched.

## Settings

| Variable | Default | Purpose |
|---|---|---|
| `MAIL_HOST`, `MAIL_PORT` | `imap.gmail.com`, `993` | IMAP server |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | required | Account and Gmail App Password |
| `MAIL_FOLDER` | `INBOX` | Folder searched |
| `MAIL_LOOKBACK_DAYS` | `2` | How far back to search; `0` is today only |
| `MAIL_PUBLISH_MARKER_ENABLED`, `MAIL_PUBLISH_MARKER_LABEL` | `true`, `Published` | Labelling of sent mails |
| `MAIL_RUN_ON_STARTUP` | `false` | One run at start |
| `FETCHER_SCHEDULE_ENABLED` | `false` | In-process cron `0 0 9,14,21 * * *` (Asia/Kolkata) |
| `FETCHER_HEARTBEAT_ENABLED`, `KAFKA_HEARTBEAT_TOPIC` | `true`, `spendsense.heartbeat` | Heartbeat |
| `KAFKA_EMAIL_TOPIC` | `spendsense.raw-emails` | Default output topic |
| `TRIGGER_SECRET` | required for `/runs` | Shared secret of the trigger |
| `KAFKA_BOOTSTRAP_SERVERS`, `SPRING_PROFILES_ACTIVE`, `KAFKA_USERNAME`, `KAFKA_PASSWORD`, `KAFKA_CA_CERT`, `KAFKA_SASL_MECHANISM` | see [Kafka connection](10-infrastructure-deployment.md#kafka-connection) | Broker |
| `PORT`, `LOG_LEVEL` | `8080`, `INFO` | Web port, log level |

Build, run and deploy steps are in the fetcher repository's README.
