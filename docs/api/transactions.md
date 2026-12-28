# Transactions

[API conventions and errors](README.md). Rules behind these endpoints are in [business rules](../08-business-rules.md).

## The transaction object

| Field | Type | Notes |
|---|---|---|
| `id` | number | |
| `kind` | `EXPENSE`, `INCOME`, `REFUND`, `TRANSFER`, `INVESTMENT` | |
| `direction` | `DEBIT`, `CREDIT` | |
| `status` | `NEW`, `REVIEWED`, `IGNORED` | |
| `source` | `BANK`, `MANUAL`, `IMPORT` | |
| `amount` | money string | |
| `txnDate` | date | |
| `occurredAt` | time or null | null for manual rows |
| `channel` | `UPI`, `CARD`, `NEFT` or null | null for manual rows |
| `accountId`, `categoryId` | number or null | |
| `counterpartyName`, `counterpartyVpa`, `referenceNo`, `note` | string or null | |
| `version` | number | send it back with `PATCH` |

Single-transaction answers add:

| Field | Notes |
|---|---|
| `splits` | `[{friendId, friendName, amount}]`, ordered by name |
| `myShare` | `amount` minus the splits |

## `GET /api/transactions`

All filters are optional and combine.

| Parameter | Example |
|---|---|
| `month` | `2026-12` |
| `status` | `NEW` |
| `kind` | `EXPENSE` |
| `accountId`, `categoryId` | `1` |
| `page`, `size` | `0`, `20` |

```http
GET /api/transactions?month=2026-12&status=NEW&kind=EXPENSE&size=1

200
{
  "content": [
    {
      "id": 1, "kind": "EXPENSE", "direction": "DEBIT", "status": "NEW", "source": "BANK",
      "amount": "1200.00", "txnDate": "2026-12-20", "occurredAt": "2026-12-20T15:03:42+05:30",
      "channel": "UPI", "accountId": 1, "categoryId": null,
      "counterpartyName": "SAMPLE CAFE", "counterpartyVpa": "cafe@okbank",
      "referenceNo": "400000000001", "note": null, "version": 0
    }
  ],
  "page": {"size": 1, "number": 0, "totalElements": 2, "totalPages": 2}
}
```

## `GET /api/transactions/{id}`

```http
GET /api/transactions/1

200
{
  "id": 1, "kind": "EXPENSE", "direction": "DEBIT", "status": "NEW", "source": "BANK",
  "amount": "1200.00", "txnDate": "2026-12-20", "occurredAt": "2026-12-20T15:03:42+05:30",
  "channel": "UPI", "accountId": 1, "categoryId": null,
  "counterpartyName": "SAMPLE CAFE", "counterpartyVpa": "cafe@okbank",
  "referenceNo": "400000000001", "note": null, "version": 0,
  "splits": [], "myShare": "1200.00"
}
```

```http
GET /api/transactions/999

404
{"detail":"Not found","instance":"/api/transactions/999","status":404,"title":"Not Found","code":"NOT_FOUND","requestId":"19f7f593-ec31-4ad1-8c18-c09fd9a37db3"}
```

## `POST /api/transactions`

Adds a manual row, such as a cash payment. It is created `REVIEWED`.

| Field | Required |
|---|---|
| `kind`, `direction`, `txnDate` | yes |
| `amount` | yes, above 0 |
| `accountId`, `categoryId` | no; must be your own |
| `counterpartyName`, `counterpartyVpa`, `referenceNo`, `note` | no |

Without `categoryId`, a category may be [suggested](../08-business-rules.md#suggested-category).

```http
POST /api/transactions
{"kind": "EXPENSE", "direction": "DEBIT", "amount": "250.00", "txnDate": "2026-12-23",
 "categoryId": 2, "counterpartyName": "Vegetable vendor", "note": "Cash"}

201
{
  "id": 5, "kind": "EXPENSE", "direction": "DEBIT", "status": "REVIEWED", "source": "MANUAL",
  "amount": "250.00", "txnDate": "2026-12-23", "occurredAt": null, "channel": null,
  "accountId": null, "categoryId": 2, "counterpartyName": "Vegetable vendor", "counterpartyVpa": null,
  "referenceNo": null, "note": "Cash", "version": 0, "splits": [], "myShare": "250.00"
}
```

Errors:

| Request | Answer |
|---|---|
| `{"direction": "DEBIT", "amount": -5}` | 400 `VALIDATION_FAILED`, `{"amount":"must be greater than 0","kind":"must not be null","txnDate":"must not be null"}` |
| `"amount": "1.005"` | 400 `VALIDATION_FAILED`, `{"amount":"numeric value out of bounds (<12 digits>.<2 digits> expected)"}` |
| `"txnDate": "24-12-2026"` | 400 `VALIDATION_FAILED`, `{"txnDate":"must be a date such as 2026-12-31"}` |
| `"kind": "INCOME", "direction": "DEBIT"` | 400 `KIND_DIRECTION_MISMATCH`, `INCOME does not fit a DEBIT` |
| `"categoryId": 9999` | 404 `NOT_FOUND` |

## `POST /api/transactions/import`

Stores earlier records in bulk. Rows get source `IMPORT` and status `REVIEWED`, and can be edited and deleted like manual
rows. Sending the same request again adds nothing. All rows are stored, or none.

| Field | Rules |
|---|---|
| `dryRun` | optional; `true` reports every outcome and stores nothing |
| `rows` | required, at most 5000 |
| `rows[].importKey` | required, up to 100 characters, not repeated in the request; names the row for good |
| `rows[].kind`, `direction`, `amount`, `txnDate` | required, as for `POST /api/transactions` |
| `rows[].accountId`, `categoryId`, `counterpartyName`, `note` | optional |

| `outcome` | Meaning | `transactionId` |
|---|---|---|
| `IMPORTED` | stored | the new row; null in a dry run |
| `ALREADY_IMPORTED` | the key was stored before; that row is left as it is | the stored row |
| `MATCHED_BANK_ROW` | a bank row has the same date, amount and direction; not stored | the bank row |

One bank row matches at most one imported row. `unmatchedBankTransactionIds` lists the bank rows dated between the first
and the last imported row that matched nothing: check them for payments recorded on another date.

```http
POST /api/transactions/import
{"dryRun": true, "rows": [
  {"importKey": "9eb0db59eb210bbe11d845367e87a5fc", "kind": "EXPENSE", "direction": "DEBIT", "amount": "35.00", "txnDate": "2024-04-01", "counterpartyName": "Food", "note": "Extra sauce", "accountId": 1, "categoryId": 1},
  {"importKey": "doc-example", "kind": "INVESTMENT", "direction": "DEBIT", "amount": "650.00", "txnDate": "2024-04-01", "counterpartyName": "Index fund", "accountId": 1}]}

200
{"imported":1,"alreadyImported":1,"matchedBankRow":0,"rows":[{"importKey":"9eb0db59eb210bbe11d845367e87a5fc","outcome":"ALREADY_IMPORTED","transactionId":2},{"importKey":"doc-example","outcome":"IMPORTED","transactionId":null}],"unmatchedBankTransactionIds":[]}
```

```http
an amount of "0" in the first row
400
{"detail":"Some fields are not valid","instance":"/api/transactions/import","status":400,"title":"Bad Request","code":"VALIDATION_FAILED","requestId":"0c7694d0-4fd5-44e6-bc3c-70918daef68e","errors":{"rows[0].amount":"must be greater than 0"}}
```

```http
kind INCOME on a DEBIT
400
{"detail":"The kind does not fit the direction","instance":"/api/transactions/import","status":400,"title":"Bad Request","code":"KIND_DIRECTION_MISMATCH","requestId":"770b9ee3-70b8-4e50-8184-f11cdfecf177","errors":{"rows[0].kind":"INCOME does not fit a DEBIT"}}
```

An `accountId` or `categoryId` that is not yours answers 404 `NOT_FOUND`.

## `PATCH /api/transactions/{id}`

`version` is required. Other fields are optional; omitted or `null` fields stay as they are.

| Field | Bank row | Manual row |
|---|---|---|
| `kind`, `status` (`REVIEWED`, `IGNORED`), `categoryId`, `note` (`""` removes it) | yes | yes |
| `amount`, `direction`, `txnDate`, `accountId`, `counterpartyName`, `counterpartyVpa`, `referenceNo` | 409 | yes |

```http
PATCH /api/transactions/1
{"version": 0, "categoryId": 1, "note": "Team lunch", "status": "REVIEWED"}

200
{
  "id": 1, "kind": "EXPENSE", "direction": "DEBIT", "status": "REVIEWED", "source": "BANK",
  "amount": "1200.00", "txnDate": "2026-12-20", "occurredAt": "2026-12-20T15:03:42+05:30",
  "channel": "UPI", "accountId": 1, "categoryId": 1,
  "counterpartyName": "SAMPLE CAFE", "counterpartyVpa": "cafe@okbank",
  "referenceNo": "400000000001", "note": "Team lunch", "version": 1,
  "splits": [], "myShare": "1200.00"
}
```

Errors:

| Request | Answer |
|---|---|
| the old `version` again | 409 `STALE_VERSION` |
| no `version` | 400 `VALIDATION_FAILED`, `{"version":"must not be null"}` |
| `amount` on a bank row | 409 `BANK_FACT_READ_ONLY` |
| `"status": "NEW"` | 400 `INVALID_STATUS` |
| `"kind": "INCOME"` on a debit | 400 `KIND_DIRECTION_MISMATCH` |
| `"kind": "TRANSFER"` on a split row | 409 `ROW_IS_SPLIT` |
| lower `amount` than the linked repayments | 409 `ROW_HAS_REPAYMENTS` |

```http
409
{"detail":"Changed since it was loaded; load it again","instance":"/api/transactions/1","status":409,"title":"Conflict","code":"STALE_VERSION","requestId":"44bb93a1-3c32-4fd8-97af-d4414084b8d3"}
```

## `DELETE /api/transactions/{id}`

Manual rows only. Its splits go with it.

```http
DELETE /api/transactions/5

204
```

```http
DELETE /api/transactions/3            (a bank row)

409
{"detail":"A bank row cannot be deleted; ignore it instead","instance":"/api/transactions/3","status":409,"title":"Conflict","code":"BANK_ROW_NOT_DELETABLE","requestId":"ccc5fadc-66da-4b3f-925f-6ec6e244faa9"}
```

A row with linked repayments answers 409 `ROW_HAS_REPAYMENTS`.

## `PUT /api/transactions/{id}/splits`

Replaces **all** shares. The body is an array; `[]` removes the split. Returns the transaction. It does not change
`version`.

```http
PUT /api/transactions/1/splits
[{"friendId": 1, "amount": "400.00"}, {"friendId": 2, "amount": "300.00"}]

200
{
  "id": 1, "kind": "EXPENSE", "direction": "DEBIT", "status": "REVIEWED", "source": "BANK",
  "amount": "1200.00", "txnDate": "2026-12-20", "occurredAt": "2026-12-20T15:03:42+05:30",
  "channel": "UPI", "accountId": 1, "categoryId": 1,
  "counterpartyName": "SAMPLE CAFE", "counterpartyVpa": "cafe@okbank",
  "referenceNo": "400000000001", "note": "Team lunch", "version": 1,
  "splits": [
    {"friendId": 2, "friendName": "Meera K", "amount": "300.00"},
    {"friendId": 1, "friendName": "Ravi", "amount": "400.00"}
  ],
  "myShare": "500.00"
}
```

Errors:

| Request | Answer |
|---|---|
| shares above the amount | 409 `SHARES_EXCEED_AMOUNT` |
| one friend twice | 400 `DUPLICATE_SHARE` |
| second element with `"amount": "0"` | 400 `VALIDATION_FAILED`, `{"[1].amount":"must be greater than 0"}` |
| unknown `friendId` | 404 `NOT_FOUND` |
| row is not an expense | 409 `NOT_AN_EXPENSE` |
