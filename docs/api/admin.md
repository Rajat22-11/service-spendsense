# Admin

All paths under `/api/admin/` need role `ADMIN`. [API conventions and errors](README.md)

```http
GET /api/admin/users                 (as a USER)

403
{"detail":"Not allowed","instance":"/api/admin/users","status":403,"title":"Forbidden","code":"FORBIDDEN","requestId":"a84d2e84-f21f-4433-b05c-84e48b0210d1"}
```

## Users

### `GET /api/admin/users`

```http
200
{
  "content": [
    {"id": 2, "email": "asha@example.com", "displayName": "Asha", "role": "USER", "active": true, "createdAt": "2026-12-28T08:16:32.304325Z"},
    {"id": 1, "email": "owner@example.com", "displayName": "Owner", "role": "ADMIN", "active": true, "createdAt": "2026-12-28T08:16:12.994389Z"}
  ],
  "page": {"size": 20, "number": 0, "totalElements": 2, "totalPages": 1}
}
```

### `PATCH /api/admin/users/{id}`

Activates or deactivates. An admin can deactivate themselves; take care.

```http
PATCH /api/admin/users/2
{"active": false}

200
{"id":2,"email":"asha@example.com","displayName":"Asha","role":"USER","active":false,"createdAt":"2026-12-28T08:16:32.304325Z"}
```

## Mailbox mappings

A mapping says which user owns the events of a fetcher mailbox. A mailbox id belongs to at most one user.

### `GET /api/admin/mailboxes`

```http
200
{
  "content": [
    {"id": 2, "userId": 2, "mailboxId": "second"},
    {"id": 1, "userId": 1, "mailboxId": "primary"}
  ],
  "page": {"size": 20, "number": 0, "totalElements": 2, "totalPages": 1}
}
```

### `POST /api/admin/mailboxes`

```http
POST /api/admin/mailboxes
{"userId": 2, "mailboxId": "second"}

201
{"id":2,"userId":2,"mailboxId":"second"}
```

| Case | Answer |
|---|---|
| already mapped | 409 `MAILBOX_TAKEN`, `Mailbox is already mapped` |
| unknown `userId` | 404 `NOT_FOUND` |

### `DELETE /api/admin/mailboxes/{id}`

`{id}` is the mapping's id. Rows already stored stay with the user; later events of the mailbox become failures.

```http
204
```

## Ingestion failures

Events that could not be stored. **`payload` contains bank data.**

| Field | Notes |
|---|---|
| `reason` | `INVALID_EVENT`, `UNKNOWN_MAILBOX`, `UNEXPECTED_ERROR` |
| `detail` | field and problem, or the exception type |
| `mailboxId` | if readable from the payload |
| `payload` | the raw record value |
| `topic`, `partition`, `offset` | position on Kafka |
| `createdAt` | first failure |

### `GET /api/admin/ingestion-failures`

```http
200
{
  "content": [
    {"id": 3, "reason": "INVALID_EVENT", "detail": "not readable JSON", "mailboxId": null,
     "payload": "not json", "topic": "spendsense.transactions", "partition": 0, "offset": 2,
     "createdAt": "2026-12-28T08:16:25.387786Z"},
    {"id": 2, "reason": "UNKNOWN_MAILBOX", "detail": "source.mailboxId is not mapped to a user",
     "mailboxId": "second", "payload": "{\"schemaVersion\": 1, \"eventType\": \"TRANSACTION\", ...}",
     "topic": "spendsense.transactions", "partition": 0, "offset": 1,
     "createdAt": "2026-12-28T08:16:25.375734Z"}
  ],
  "page": {"size": 20, "number": 0, "totalElements": 2, "totalPages": 1}
}
```

### `POST /api/admin/ingestion-failures/{id}/retry`

Processes the stored payload again. On success the failure is removed.

```http
POST /api/admin/ingestion-failures/2/retry

204
```

If it still cannot be stored, the failure stays:

```http
409
{"detail":"Still not stored: source.mailboxId is not mapped to a user","instance":"/api/admin/ingestion-failures/2/retry","status":409,"title":"Conflict","code":"EVENT_STILL_REJECTED","requestId":"8f623ee5-42f5-4eda-9965-32596c1eae42"}
```

### `DELETE /api/admin/ingestion-failures/{id}`

Dismisses a failure and its payload. It cannot be recovered through the API.

```http
204
```
