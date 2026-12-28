# Friends and settlements

[API conventions and errors](README.md). Splits are set on a [transaction](transactions.md#put-apitransactionsidsplits).

A friend object is `{id, name, active, balance}`. A positive `balance` means the friend owes you; a negative one means you
owe them.

## `GET /api/friends`

Includes inactive friends.

```http
200
{
  "content": [
    {"id": 2, "name": "Meera K", "active": false, "balance": "-50.00"},
    {"id": 1, "name": "Ravi", "active": true, "balance": "0.00"}
  ],
  "page": {"size": 20, "number": 0, "totalElements": 2, "totalPages": 1}
}
```

## `POST /api/friends`

```http
POST /api/friends
{"name": "Ravi"}

201
{"id":1,"name":"Ravi","active":true,"balance":"0.00"}
```

```http
the same name again
409
{"detail":"This name is already in use","instance":"/api/friends","status":409,"title":"Conflict","code":"NAME_TAKEN","requestId":"7b886e18-1c41-47d2-bcbc-36b7f46b600e"}
```

## `PATCH /api/friends/{id}`

Renames or deactivates. Both fields are optional; `name` must not be blank.

```http
PATCH /api/friends/2
{"name": "Meera K", "active": false}

200
{"id":2,"name":"Meera K","active":false,"balance":"0.00"}
```

Friends cannot be deleted. `active` is a flag for the UI: the service still accepts shares and settlements for an inactive
friend.

## `GET /api/friends/{id}/history`

Shares and repayments together, newest first.

| Field | Notes |
|---|---|
| `type` | `SHARE` or `SETTLEMENT` |
| `id` | id of the split or settlement, so it is unique only within its `type` |
| `txnId` | null for a cash settlement |
| `date` | transaction date of a share, `settledOn` of a settlement |
| `note` | for a share, the transaction's note, else its counterparty name |

```http
GET /api/friends/1/history

200
{
  "content": [
    {"type": "SETTLEMENT", "id": 1, "txnId": 2, "date": "2026-12-21", "amount": "400.00", "note": "UPI back"},
    {"type": "SHARE", "id": 1, "txnId": 1, "date": "2026-12-20", "amount": "400.00", "note": "Team lunch"}
  ],
  "page": {"size": 20, "number": 0, "totalElements": 2, "totalPages": 1}
}
```

## `POST /api/settlements`

Records that a friend paid you.

| Field | Required | Notes |
|---|---|---|
| `friendId` | yes | |
| `amount` | yes | above 0 |
| `settledOn` | yes | date |
| `txnId` | no | a `CREDIT` row the money arrived in; omit for cash |
| `note` | no | |

Linked to a bank credit:

```http
POST /api/settlements
{"friendId": 1, "txnId": 2, "amount": "400.00", "settledOn": "2026-12-21", "note": "UPI back"}

201
{"id":1,"friendId":1,"txnId":2,"amount":"400.00","settledOn":"2026-12-21","note":"UPI back"}
```

The linked row becomes `REVIEWED` and its `version` goes up, so reload it before the next `PATCH`.

In cash:

```http
POST /api/settlements
{"friendId": 2, "amount": "350.00", "settledOn": "2026-12-22"}

201
{"id":2,"friendId":2,"txnId":null,"amount":"350.00","settledOn":"2026-12-22","note":null}
```

Errors:

| Case | Answer |
|---|---|
| `txnId` is a debit | 409 `NOT_A_CREDIT`, `A repayment can only be linked to a credit` |
| the friend is already linked to the row | 409 `REPAYMENT_EXISTS` |
| linked total above the row's amount | 409 `REPAYMENTS_EXCEED_AMOUNT` |
| unknown friend or row | 404 `NOT_FOUND` |

```http
409
{"detail":"The linked repayments are more than the amount","instance":"/api/settlements","status":409,"title":"Conflict","code":"REPAYMENTS_EXCEED_AMOUNT","requestId":"2c35c975-13b6-4427-89c9-533089de4821"}
```

A cash settlement may exceed what the friend owes; the balance then turns negative.

## `DELETE /api/settlements/{id}`

Undoes a settlement. A linked row stays `REVIEWED`.

```http
DELETE /api/settlements/2

204
```

There is no endpoint that lists settlements. Their ids come from the create answer and from a friend's history.
