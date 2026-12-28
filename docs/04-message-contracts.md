# Message contracts

All values are JSON. Record keys are strings. No type headers are added. All examples use fake data.

## RawEmail

Fetcher to parser, topic `spendsense.raw-emails`.

```json
{
  "messageId": "<upi-debit@test>",
  "mailboxId": "primary",
  "filterId": "hdfc-alerts",
  "tags": {"bank": "HDFC"},
  "from": "alerts@hdfcbank.bank.in",
  "subject": "You have done a UPI txn. Check details!",
  "receivedAt": "2026-12-24T09:33:42Z",
  "bodyText": "Rs.40.00 is debited from your account ending 5678 towards VPA ****0000@okbank (SAMPLE STORE) on 24-12-26. UPI transaction reference no.: 400000000001. If you did not authorize this.",
  "bodyHtml": null,
  "truncated": false,
  "schemaVersion": 1
}
```

The heartbeat has the same shape with `messageId` `heartbeat-<uuid>`, `mailboxId` `system`, `filterId` `heartbeat`,
tags `{"type":"heartbeat","process":"false"}` and an empty body.

## ParsedEvent

Parser to ledger, topic `spendsense.transactions`. Money is a string with 2 decimals. Unknown values are `null`, and keys
are never omitted.

```json
{
  "schemaVersion": 1,
  "eventId": "da157948-58a6-3deb-b8a5-5509d3de4be4",
  "eventType": "TRANSACTION",
  "dedupeKey": "HDFC|BANK_ACCOUNT|5678|DEBIT|400000000001",
  "processedAt": "2026-12-26T00:00:00Z",
  "source": {
    "messageId": "<upi-debit@test>",
    "mailboxId": "primary",
    "filterId": "hdfc-alerts",
    "from": "alerts@hdfcbank.bank.in",
    "subject": "You have done a UPI txn. Check details!",
    "receivedAt": "2026-12-24T09:33:42Z",
    "matchedText": "Rs.40.00 is debited from your account ending 5678 towards VPA ****0000@okbank (SAMPLE STORE) on 24-12-26. UPI transaction reference no.: 400000000001"
  },
  "parser": {"ruleId": "hdfc-upi-debit", "version": 1},
  "account": {"bank": "HDFC", "instrument": "BANK_ACCOUNT", "last4": "5678", "cardProduct": null},
  "transaction": {
    "type": "UPI_DEBIT", "direction": "DEBIT", "nature": "SPEND", "channel": "UPI",
    "amount": "40.00", "currency": "INR",
    "transactionDate": "2026-12-24", "occurredAt": "2026-12-24T15:03:42+05:30", "timePrecision": "RECEIVED",
    "referenceNo": "400000000001", "availableBalance": null
  },
  "counterparty": {"name": "SAMPLE STORE", "vpa": "****0000@okbank", "vpaMasked": true},
  "statement": null,
  "tags": {"bank": "HDFC"}
}
```

A card statement has `eventType` `CARD_STATEMENT`, `transaction` and `counterparty` `null`, and:

```json
{
  "dedupeKey": "HDFC|STATEMENT|Pixel Play|2026-11",
  "account": {"bank": "HDFC", "instrument": "CREDIT_CARD", "last4": null, "cardProduct": "Pixel Play"},
  "statement": {"period": "2026-11", "totalDue": "14847.95", "minimumDue": "789.46", "dueDate": "2027-01-02"}
}
```

### What the ledger reads

The ledger ignores every field not listed here, including unknown ones.

| Field | Required | Used as |
|---|---|---|
| `schemaVersion` | yes, must be the integer `1` | gate |
| `eventType` | yes: `TRANSACTION`, `CARD_STATEMENT` | routing |
| `dedupeKey` | yes | `dedupe_key` |
| `source.mailboxId` | yes | decides the owner |
| `source.matchedText` | no | `matched_text` |
| `parser.ruleId` | no | `rule_id` |
| `account.bank`, `account.instrument` | yes; `BANK_ACCOUNT` or `CREDIT_CARD`, never `CASH` | account |
| `account.last4` | no | account |
| `account.cardProduct` | for statements | account, statement |
| `transaction.direction`, `nature`, `channel` | for transactions | `direction`, `kind`, `channel` |
| `transaction.amount` | for transactions, above 0 | `amount` |
| `transaction.transactionDate` | for transactions | `txn_date` |
| `transaction.occurredAt`, `referenceNo` | no | `occurred_at`, `reference_no` |
| `counterparty.name`, `vpa` | no | counterparty columns |
| `statement.period`, `totalDue`, `minimumDue`, `dueDate` | for statements | `card_statement` |

An amount must match `-?\d{1,12}(\.\d{1,2})?` and be a string. `nature` must be one of `SPEND`, `INCOME`, `REFUND`,
`BILL_PAYMENT` and must fit the direction. `INFO` is not a transaction.

Changing this contract: adding a field is safe. A change of meaning or shape needs a new `schemaVersion`, and the ledger
must be updated first, because it rejects versions it does not know.

## ParseFailure

Parser output on `spendsense.parse-failed`. Nothing consumes it automatically.

```json
{
  "schemaVersion": 1,
  "reason": "NO_PARSER_MATCHED",
  "detail": "no rule matched; filterId=hdfc-alerts",
  "ruleId": null,
  "failedAt": "2026-12-26T00:00:00Z",
  "rawEmail": {"messageId": "<unknown@test>", "mailboxId": "primary", "...": "the whole RawEmail"},
  "rawBytesBase64": null
}
```

Reasons: `NO_PARSER_MATCHED`, `AMBIGUOUS_MATCH`, `MISSING_FIELD`, `INVALID_VALUE`, `UNSUPPORTED_SCHEMA`,
`DESERIALIZATION_ERROR`, `UNEXPECTED_ERROR`. For `DESERIALIZATION_ERROR`, `rawEmail` is `null` and `rawBytesBase64` holds
the record.
