# Email parser (`email-parser-module`)

Consumes `spendsense.raw-emails` and publishes one outcome per mail. It has no database and no business API: its only
HTTP endpoint is `GET /actuator/health`.

## Code layout (`com.spendsense.parser`)

Dependencies point one way: `messaging -> processing -> parsing -> contract`.

| Package | Role |
|---|---|
| `messaging` | `RawEmailListener`, `EventPublisher`, `FailurePublisher`. The only code that knows Kafka |
| `processing` | `ProcessingService` (the gate), `EventValidator`, `EventFactory` (ids, dedupe key, time) |
| `parsing` | `TextNormalizer`, `Values` (strict amounts and dates), `ParserRegistry` |
| `parsing/hdfc` | One class per mail format |
| `contract` | Input, output and failure records |

## Processing one mail

```mermaid
flowchart TD
    in(["RawEmail"]) --> hb{"heartbeat?"}
    hb -->|yes| ign(["IGNORED"])
    hb -->|no| ver{"schemaVersion above 1?"}
    ver -->|yes| f1(["FAILED: UNSUPPORTED_SCHEMA"])
    ver -->|no| norm["normalise to one line"]
    norm --> blank{"empty?"}
    blank -->|yes| f2(["FAILED: MISSING_FIELD"])
    blank -->|no| rules["run every rule"]
    rules --> n{"how many matched?"}
    n -->|0, with an ignore phrase| ign
    n -->|0| f3(["FAILED: NO_PARSER_MATCHED"])
    n -->|2 or more| f4(["FAILED: AMBIGUOUS_MATCH"])
    n -->|1| val{"values valid?"}
    val -->|no| f5(["FAILED: MISSING_FIELD or INVALID_VALUE"])
    val -->|yes| out(["PARSED: ParsedEvent"])
```

- A record is a heartbeat if its `message-type` header or `filterId` is `heartbeat`, or its tag `process` is `false`.
- Normalising unescapes HTML entities, removes invisible characters, writes the rupee sign as `Rs.` and collapses
  whitespace.
- Ignore phrases: `your otp`, `credit card application`. They apply only when no rule matched.
- Validation: amount above 0; date not later than one day after the mail was received.

A rule must match a whole sentence. There is no fallback such as "take the first amount", so a changed bank wording
produces a visible failure instead of a wrong row.

## Rules

| `ruleId` | Type | Matches text such as |
|---|---|---|
| `hdfc-card-spend` | `CARD_SPEND` | `using your HDFC Bank <product> Credit Card ending with 1234. We noticed a transaction of Rs. 100.00 at <merchant> on 19/12/26 at 22:22` |
| `hdfc-card-refund` | `CARD_REFUND` | `A transaction reversal of Rs. 100.00 has been initiated to your HDFC Bank <product> Credit Card ending with 1234. From Merchant: <m> Date & Time: 19/12/26 22:22` |
| `hdfc-card-payment` | `CARD_BILL_PAYMENT` | `We have received payment of INR 100.00 on your <product> credit card on 19/12/26 22:22` |
| `hdfc-card-statement` | `CARD_STATEMENT` | `Total Amount Due Rs. 100.00 Minimum Amount Due Rs. 10.00 Payment Due Date 02-01-2027` |
| `hdfc-upi-debit` | `UPI_DEBIT` | `Rs.40.00 is debited from your account ending 5678 towards VPA <vpa> (<name>) on 24-12-26. UPI transaction reference no.: 400000000001` |
| `hdfc-upi-debit-short` | `UPI_DEBIT` | `Rs.40.00 has been debited from account 5678 to account <x> on 24-12-26. Your UPI transaction reference number is 400000000001` |
| `hdfc-upi-credit` | `UPI_CREDIT` | `Rs.40.00 has been successfully credited to your HDFC Bank account ending in 5678. ... Date: 24-12-26 b. Sender: <name> (VPA: <vpa>) c. UPI Reference No.: 400000000001` |
| `hdfc-upi-credit-short` | `UPI_CREDIT` | `Rs.40.00 is successfully credited to your account **5678 by VPA <vpa> <name> on 24-12-26. Your UPI transaction reference number is 400000000001` |
| `hdfc-neft-deposit` | `NEFT_CREDIT` | `Amount received: INR 100.00 Account: XX5678 Date: 24-DEC-2026 Reference Details: NEFT Cr-<IFSC>-<sender>-...-<ref> Available Balance: INR 500.00` |
| `hdfc-neft-added` | `NEFT_CREDIT` | `Rs.INR 100.00 has been successfully added to your account ending XX5678 from NEFT Cr-... on 24-DEC-2026. The available balance in your account is Rs. INR 500.00` |

A statement body names neither card nor month. Both come from the subject, which must read
`HDFC Bank <product> Credit Card Statement - <Month>-<yyyy>`.

The parser's README marks which formats were confirmed on real mail: card spend, UPI debit and UPI credit. The others are
tested only against sample text. Debit card, ATM, IMPS, outgoing NEFT, EMI and e-mandate mails are not supported.

## Type to meaning

| Type | Direction | Nature | Channel | Ledger kind |
|---|---|---|---|---|
| `CARD_SPEND` | `DEBIT` | `SPEND` | `CARD` | `EXPENSE` |
| `CARD_REFUND` | `CREDIT` | `REFUND` | `CARD` | `REFUND` |
| `CARD_BILL_PAYMENT` | `CREDIT` | `BILL_PAYMENT` | `CARD` | `TRANSFER` |
| `CARD_STATEMENT` | none | `INFO` | `CARD` | stored as a statement |
| `UPI_DEBIT` | `DEBIT` | `SPEND` | `UPI` | `EXPENSE` |
| `UPI_CREDIT` | `CREDIT` | `INCOME` | `UPI` | `INCOME` |
| `NEFT_CREDIT` | `CREDIT` | `INCOME` | `NEFT` | `INCOME` |

## Derived fields

| Field | Rule |
|---|---|
| `eventId` | UUID from `mailboxId\|messageId`, so a replay gives the same id |
| `dedupeKey`, statement | `HDFC\|STATEMENT\|<product>\|<yyyy-MM>` |
| `dedupeKey`, bank account with a reference | `HDFC\|BANK_ACCOUNT\|<last4>\|<direction>\|<reference>` |
| `dedupeKey`, everything else | `MSG\|<mailboxId>\|<messageId>` |
| `occurredAt` | The mail's time if it has one (`MINUTE`); else the received time if the date is the same day (`RECEIVED`); else midnight (`DATE_ONLY`) |
| Counterparty | For card mails a merchant containing `@` is a VPA, not a name. `vpaMasked` is true when the VPA contains `*` |

The reference-based key means that two different mails about one bank transaction become one row.

## Error handling

| Problem | Behaviour |
|---|---|
| Value is not readable JSON | `DESERIALIZATION_ERROR` with the raw bytes in Base64 |
| Unexpected exception | 3 attempts, then `UNEXPECTED_ERROR` |
| Publish not acknowledged | Retried without limit, backoff 1 s to 30 s. The offset is not committed |

Offsets are committed per record (`ack-mode: record`, concurrency 2). Outcomes are counted in the metric
`parser.outcome` and logged as `messageId=... outcome=PARSED|IGNORED|FAILED ruleId=...`. Logs never hold bodies, names,
VPAs or account digits.

## Settings

| Setting | Value |
|---|---|
| Consumer group | `spendsense-email-parser`, `auto-offset-reset: earliest` |
| Topics | `parser.topics.raw-emails`, `.transactions`, `.parse-failed` |
| `parser.zone` | `Asia/Kolkata` |
| Environment | `KAFKA_BOOTSTRAP_SERVERS`, `SPRING_PROFILES_ACTIVE`, `KAFKA_USERNAME`, `KAFKA_PASSWORD`, `KAFKA_CA_CERT`, `KAFKA_SASL_MECHANISM`, `PORT`, `LOG_LEVEL` |

To check a new mail format against live mail without publishing or committing, run `.\scripts\live.ps1 preview` in the
parser repository.
