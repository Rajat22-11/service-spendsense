# Users and sign-up

[API conventions and errors](README.md)

## `GET /actuator/health`

No login.

```http
200
{"groups":["liveness","readiness"],"status":"UP"}
```

With the database unreachable:

```http
503
{"groups":["liveness","readiness"],"status":"DOWN"}
```

## `POST /api/auth/register`

Creates a `USER` with the default categories. No login. Exists only when `APP_REGISTRATION_ENABLED=true`.

| Field | Rules |
|---|---|
| `email` | required, well-formed, unique ignoring case |
| `password` | required, 1 to 72 bytes |
| `displayName` | required |

```http
POST /api/auth/register
{"email": "asha@example.com", "password": "another horse", "displayName": "Asha"}

201
{"id":2,"email":"asha@example.com","displayName":"Asha","role":"USER","active":true,"createdAt":"2026-12-28T08:16:32.304325400Z"}
```

A new user has no mailbox. An admin has to [map one](admin.md#mailbox-mappings) before events arrive for them.

Errors:

```http
{"email": "nope", "password": "", "displayName": ""}
400
{"detail":"Some fields are not valid","instance":"/api/auth/register","status":400,"title":"Bad Request","code":"VALIDATION_FAILED","requestId":"2b8afa7a-56e9-42ff-a2bc-dbba22e83b31","errors":{"displayName":"must not be blank","email":"must be a well-formed email address","password":"must not be blank"}}
```

```http
{"email": "ASHA@EXAMPLE.COM", "password": "p", "displayName": "A"}
409
{"detail":"Email is already in use","instance":"/api/auth/register","status":409,"title":"Conflict","code":"EMAIL_TAKEN","requestId":"3e5d8a55-7a16-4cc6-800d-b167da744696"}
```

```http
password of 73 bytes
400
{"detail":"Password must have 1 to 72 bytes","instance":"/api/auth/register","status":400,"title":"Bad Request","code":"INVALID_PASSWORD","requestId":"833597aa-18b3-4467-81b8-9e3cf5d2701c"}
```

When sign-up is off:

```http
404
{"detail":"Not found","instance":"/api/auth/register","status":404,"title":"Not Found","code":"NOT_FOUND","requestId":"761eaeab-2bcf-474a-9535-7166cfad2163"}
```

## `GET /api/me`

The logged-in user. Also the way to check credentials.

```http
200
{"id":1,"email":"owner@example.com","displayName":"Owner","role":"ADMIN","active":true,"createdAt":"2026-12-28T08:16:12.994389Z"}
```

```http
wrong password or deactivated user
401
{"detail":"Email or password is wrong","instance":"/api/me","status":401,"title":"Unauthorized","code":"LOGIN_FAILED","requestId":"06c53cc6-efea-4e87-bd7b-adf7773d21f4"}
```

## `PUT /api/me/password`

```http
PUT /api/me/password
{"currentPassword": "another horse", "newPassword": "a third horse"}

204
```

The next request must use the new password.

```http
{"currentPassword": "bad", "newPassword": "z"}
400
{"detail":"Current password is wrong","instance":"/api/me/password","status":400,"title":"Bad Request","code":"WRONG_CURRENT_PASSWORD","requestId":"9fde51ab-209f-49c3-b2a4-801f1a5f6cc4"}
```

## `DELETE /api/me`

Deletes the user and all their data. Permanent, with no confirmation step.

```http
DELETE /api/me

204
```
