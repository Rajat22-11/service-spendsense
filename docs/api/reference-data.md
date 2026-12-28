# Accounts, categories, statements and summary

[API conventions and errors](README.md)

## Accounts

Accounts are [created by events](../08-business-rules.md#accounts) or by the user.

An account is `id`, `name`, `bank`, `instrument` (`BANK_ACCOUNT`, `CREDIT_CARD`, `CASH`), `last4` (null for cash),
`cardProduct`, `openingBalance`, `openingDate` (nullable) and `balance` (null for a credit card). See
[balance](../08-business-rules.md#balance-of-an-account).

### `GET /api/accounts`

```http
200
{"content": [
   {"id":2,"name":"Wallet","bank":"CASH","instrument":"CASH","last4":null,"cardProduct":null,"openingBalance":"0.00","openingDate":null,"balance":"-20.00"},
   {"id":1,"name":"Salary account","bank":"HDFC","instrument":"BANK_ACCOUNT","last4":"5678","cardProduct":null,"openingBalance":"1000.00","openingDate":"2024-04-01","balance":"7815.00"}],
 "page": {"size": 20, "number": 0, "totalElements": 2, "totalPages": 1}}
```

### `POST /api/accounts`

| Field | Rules |
|---|---|
| `bank`, `name` | required |
| `instrument` | required: `BANK_ACCOUNT`, `CREDIT_CARD`, `CASH` |
| `last4` | 4 digits; required except for `CASH`, where it must be left out |
| `openingBalance` | optional, may be negative; default 0 |
| `openingDate` | optional |

```http
POST /api/accounts
{"bank": "HDFC", "instrument": "BANK_ACCOUNT", "last4": "5678", "name": "Salary account", "openingBalance": "1000", "openingDate": "2024-04-01"}

201
{"id":1,"name":"Salary account","bank":"HDFC","instrument":"BANK_ACCOUNT","last4":"5678","cardProduct":null,"openingBalance":"1000.00","openingDate":"2024-04-01","balance":"1000.00"}
```

```http
{"bank": "CASH", "instrument": "CASH", "last4": "1234", "name": "Wallet 2"}
400
{"detail":"Some fields are not valid","instance":"/api/accounts","status":400,"title":"Bad Request","code":"VALIDATION_FAILED","requestId":"5270407f-f759-4317-a9df-5ce6b5e8e953","errors":{"last4":"must be left out for cash"}}
```

An account with the same bank, instrument and digits, or a second cash account of the same bank, answers 409 `CONFLICT`.

### `PATCH /api/accounts/{id}`

Changes `name`, `openingBalance` and `openingDate`. Send at least one; the others stay. An opening date cannot be removed.

```http
PATCH /api/accounts/2
{"openingBalance": "500", "openingDate": "2024-04-01"}

200
{"id":2,"name":"Wallet","bank":"CASH","instrument":"CASH","last4":null,"cardProduct":null,"openingBalance":"500.00","openingDate":"2024-04-01","balance":"480.00"}
```

```http
PATCH /api/accounts/2
{}

400
{"detail":"Some fields are not valid","instance":"/api/accounts/2","status":400,"title":"Bad Request","code":"VALIDATION_FAILED","requestId":"e495aced-3567-430b-b1ab-e64768a9baf0","errors":{"name":"send name, openingBalance or openingDate"}}
```

An unknown id answers 404 `NOT_FOUND`.

## Categories

### `GET /api/categories`

Newest first. To fill a drop-down, ask for `size=100`.

```http
GET /api/categories?size=3

200
{
  "content": [
    {"id": 21, "name": "Other Income", "kind": "INCOME"},
    {"id": 20, "name": "Gifts Received", "kind": "INCOME"},
    {"id": 19, "name": "Investments", "kind": "INCOME"}
  ],
  "page": {"size": 3, "number": 0, "totalElements": 21, "totalPages": 7}
}
```

### `POST /api/categories`

| Field | Rules |
|---|---|
| `name` | required, unique per user (case-sensitive) |
| `kind` | `EXPENSE` or `INCOME` |

```http
POST /api/categories
{"name": "Pets", "kind": "EXPENSE"}

201
{"id":22,"name":"Pets","kind":"EXPENSE"}
```

```http
the same name again
409
{"detail":"This name is already in use","instance":"/api/categories","status":409,"title":"Conflict","code":"NAME_TAKEN","requestId":"2ebf5bfc-3cf6-4ac0-bdce-6301d6b7d13d"}
```

```http
{"name": "X", "kind": "OTHER"}
400
{"detail":"Some fields are not valid","instance":"/api/categories","status":400,"title":"Bad Request","code":"VALIDATION_FAILED","requestId":"d808ece2-aa9f-475c-b095-33ca1520e5ed","errors":{"kind":"must be one of EXPENSE, INCOME"}}
```

### `PATCH /api/categories/{id}`

Renames. The kind cannot be changed, and categories cannot be deleted.

```http
PATCH /api/categories/22
{"name": "Pet care"}

200
{"id":22,"name":"Pet care","kind":"EXPENSE"}
```

## Statements

### `GET /api/statements`

Card statements, newest period first. Read-only.

```http
200
{
  "content": [
    {"id": 1, "accountId": 2, "cardProduct": "Pixel Play", "period": "2026-11",
     "totalDue": "14847.95", "minimumDue": "789.46", "dueDate": "2027-01-02"}
  ],
  "page": {"size": 20, "number": 0, "totalElements": 1, "totalPages": 1}
}
```

`accountId` is null if no single card matched when the statement arrived.

## Summary

### `GET /api/summary?month=yyyy-MM`

`month` is required. Field definitions are in [business rules](../08-business-rules.md#monthly-summary).

```http
GET /api/summary?month=2026-12

200
{
  "month": "2026-12",
  "spent": "2143.25",
  "refunds": "0.00",
  "netSpend": "2143.25",
  "income": "0.00",
  "invested": "0.00",
  "byCategory": [
    {"categoryId": null, "name": null, "spent": "1643.25"},
    {"categoryId": 1, "name": "Food & Dining", "spent": "500.00"}
  ],
  "newCount": 2,
  "friendsOwe": "0.00"
}
```

Here the Rs. 1200.00 expense counts as 500.00, because friends hold 700.00 of it, and `income` is zero because the one
credit of the month is fully linked to a repayment.

```http
GET /api/summary

400
{"detail":"A parameter is missing or not valid","instance":"/api/summary","status":400,"title":"Bad Request","code":"INVALID_PARAMETER","requestId":"a090d99f-9860-4a9d-97b0-0e3b9647b5a5","errors":{"month":"is required"}}
```
