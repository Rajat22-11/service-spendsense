# System overview

## Purpose

A bank sends a mail for each card payment, UPI transfer, deposit and card statement. SpendSense reads those mails and
keeps a ledger from them, so that the user can review spending, split expenses with friends and see a monthly summary.

## Components

```mermaid
flowchart LR
    mailbox[("Gmail mailbox")] -->|IMAP| fetcher["email-fetcher-module"]
    fetcher --> raw[["spendsense.raw-emails"]]
    fetcher -.-> beat[["spendsense.heartbeat"]]
    raw --> parser["email-parser-module"]
    parser --> tx[["spendsense.transactions"]]
    parser --> failed[["spendsense.parse-failed"]]
    tx --> ledger["service-spendsense"]
    ledger <--> db[("Postgres")]
    ui["UI (separate Next.js project)"] -->|"REST, HTTP Basic"| ledger
```

| Component | Repository | Responsibility | State it keeps |
|---|---|---|---|
| Fetcher | `email-fetcher-module` | Select bank mails and publish them unchanged | A `Published` label in the mailbox |
| Parser | `email-parser-module` | Turn one mail into one structured event, or a failure | Kafka offsets only |
| Ledger | `service-spendsense` | Store events, hold users' edits, serve the API | Postgres |

All three are Java 21 and Spring Boot services. Each deploys separately as a free Docker web service on Render, and they
share one Aiven Kafka cluster.

Why three services: each has one reason to change. A new mail source changes the fetcher, a new mail wording changes the
parser, and a new feature changes the ledger. Kafka between them means one can be down without the others failing, as
long as it returns within the topic's retention of about 3 days.

## Kafka topics

| Topic | Producer | Consumer (group) | Record key | Value |
|---|---|---|---|---|
| `spendsense.raw-emails` | fetcher | parser (`spendsense-email-parser`) | mail `Message-ID` | [RawEmail](04-message-contracts.md#rawemail) |
| `spendsense.heartbeat` | fetcher | nobody | `heartbeat` | empty RawEmail |
| `spendsense.transactions` | parser | ledger (`spendsense-ledger`) | `bank\|instrument\|last4 or product` | [ParsedEvent](04-message-contracts.md#parsedevent) |
| `spendsense.parse-failed` | parser | nobody (inspected by hand) | mail `Message-ID` | [ParseFailure](04-message-contracts.md#parsefailure) |

The key of `spendsense.transactions` keeps the events of one account on one partition, and so in order.

## The path of one mail

```mermaid
sequenceDiagram
    autonumber
    participant GH as GitHub Actions
    participant F as Fetcher
    participant M as Mailbox
    participant K as Kafka
    participant P as Parser
    participant L as Ledger
    participant DB as Postgres
    participant U as UI

    GH->>F: POST /runs (X-Trigger-Secret)
    F->>K: heartbeat
    F->>M: search mails without the Published label
    M-->>F: candidates
    F->>F: apply filter rules
    F->>K: RawEmail to raw-emails
    K-->>F: ack
    F->>M: add the Published label
    K->>P: RawEmail
    P->>P: normalise, match one rule, validate
    P->>K: ParsedEvent to transactions
    K-->>P: ack, then commit offset
    K->>L: ParsedEvent
    L->>DB: find owner, dedupe, resolve account, suggest category, insert
    L->>K: commit offset
    U->>L: GET /api/transactions?status=NEW
    L-->>U: rows to review
    U->>L: PATCH /api/transactions/{id}
```

A UPI payment of Rs. 40 moves through the system like this:

1. The bank mails: `Rs.40.00 is debited from your account ending 5678 towards VPA ****0000@okbank (SAMPLE STORE) on 24-12-26. UPI transaction reference no.: 400000000001.`
2. The fetcher's `hdfc-alerts` filter matches the sender and the word `debited`. It publishes the text as a `RawEmail`.
3. The parser's `hdfc-upi-debit` rule matches. It publishes a `ParsedEvent` with amount `"40.00"`, direction `DEBIT`,
   nature `SPEND` and dedupe key `HDFC|BANK_ACCOUNT|5678|DEBIT|400000000001`.
4. The ledger finds the user mapped to the mail's `mailboxId`, creates the account `HDFC Account 5678` if it is new, and
   inserts a row of kind `EXPENSE` with status `NEW`.
5. The user reviews it: sets a category and a note, or splits it with a friend.

## Delivery guarantees

Every hop is at-least-once, and duplicates are removed at the end.

| Hop | How nothing is lost | How a repeat is absorbed |
|---|---|---|
| Mailbox to Kafka | The label is added only after the broker acknowledges | Same `messageId` again |
| Raw mail to event | The offset is committed only after the outcome is acknowledged | Same mail gives the same `eventId` and `dedupeKey` |
| Event to row | The offset is committed only after the row or the failure is saved | Unique `(user_id, dedupe_key)` |

The limit is Kafka retention. A message not consumed within about 3 days is gone, and the fetcher will not resend a mail
that already carries the label. See [replaying mails](11-operations.md#replay-mails).

## When things run

The free Render plan stops a service after 15 minutes without an HTTP request, and a stopped service consumes nothing.
External schedulers keep the pipeline moving.

| Scheduler | Target | When |
|---|---|---|
| GitHub Actions (fetcher repository) | `POST /runs` | minutes 17 and 47 of every hour (UTC) |
| cron-job.org, parser | `GET /actuator/health` | hours 0, 6, 12, 18 IST, minutes 0 and 5, as its README describes |
| GitHub Actions (this repository, `keep-alive`) | the ledger's `GET /actuator/health` | IST: every hour from 06:10 to 00:10, then 03:10 |

With these settings a mail can reach the ledger up to about 6 hours after it arrives, because the parser is the step
woken least often. The ledger sleeps between calls and reads the waiting events at the next one, at most about an hour
later by day and three hours at night. GitHub can start a scheduled run late. The cron-job.org jobs are configured by hand and are not
in any repository, so check the console for the actual times.
