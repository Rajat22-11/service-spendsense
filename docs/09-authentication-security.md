# Authentication and security

## Login

Every request carries HTTP Basic credentials: the email and password of a user. There are no sessions, cookies or tokens,
and no login or logout endpoint. To check credentials, a client calls `GET /api/me`.

```bash
curl -u owner@example.com https://<ledger>/api/me
# equivalent header: Authorization: Basic base64(email:password)
```

The email is matched ignoring case. Basic sends the password with every request, so use HTTPS outside your own machine.

### Failure answers

| Situation | Status | `code` |
|---|---|---|
| No credentials | 401 | `LOGIN_REQUIRED` |
| Unknown email, wrong password or inactive user | 401 | `LOGIN_FAILED` |
| Database down while checking | 503 | `SERVICE_UNAVAILABLE` |
| Logged in, but not allowed | 403 | `FORBIDDEN` |

The 401 header is `WWW-Authenticate: xBasic realm="ledger"`. The scheme is deliberately not `Basic`, which would make
browsers open their own login dialog.

## Public endpoints

Only these need no login:

- `GET /actuator/health`
- `POST /api/auth/register`, which exists only when `APP_REGISTRATION_ENABLED=true`; otherwise it answers 404

## Roles

| Role | How it is created | Access |
|---|---|---|
| `ADMIN` | The first user, from environment variables | Everything a user has, plus `/api/admin/**` |
| `USER` | Sign-up | Their own data |

No endpoint changes a role. An admin does **not** see other users' transactions through the normal endpoints, but can list
users, activate or deactivate them, map mailboxes and read ingestion failures, **whose payloads contain bank data**.

## The first admin

When the `users` table is empty, startup creates an admin from `APP_OWNER_EMAIL`, `APP_OWNER_PASSWORD_HASH` and
`APP_OWNER_MAILBOX_ID`. Startup fails if they are missing or the hash does not start with `{bcrypt}`. Later starts ignore
all three.

Make the hash:

```powershell
docker run --rm -it httpd:2.4-alpine htpasswd -nBC 10 owner
```

Use `{bcrypt}` followed by the part after `owner:`, inside single quotes in `.env`.

## Passwords

- Stored as BCrypt hashes, never returned.
- 1 to 72 bytes (BCrypt ignores anything longer), and not blank. There is no other strength rule.
- Changed with `PUT /api/me/password`, which needs the current one. A wrong current password gives 400, not 401, so that a
  UI does not log the user out.
- There is no reset. A forgotten admin password has to be fixed in the database.

## Isolation between users

1. The user id comes only from the authenticated principal. No endpoint outside `/api/admin/**` reads it from the request.
   A `userId` sent in a body is ignored.
2. Every query filters by that id.
3. The database rejects references across users (see [data model](06-data-model.md#ownership-in-the-database)).
4. Another user's id answers 404 `NOT_FOUND`, the same as an id that does not exist.
5. Ingestion assigns an event to a user only through the mailbox mapping.

`IsolationTest` checks this across the endpoints.

## Deactivating and deleting

- A deactivated user cannot log in. Their events are still stored.
- `DELETE /api/me` removes the user, everything they own and the ingestion failures of their mailboxes, immediately and
  permanently. Stop fetching their mailbox first, or later events are saved as failures with their data.
- No endpoint stops the last admin from deleting themselves. If no users remain, the next start creates the admin again
  from the environment.

## CSRF and CORS

CSRF protection is off because no cookie or session identifies the user.

`APP_CORS_ORIGIN` is the one browser origin allowed to call the API. With none set, browsers on other origins cannot.

| CORS setting | Value |
|---|---|
| Methods | `GET, POST, PUT, PATCH, DELETE` |
| Request headers | `Authorization`, `Content-Type`, `X-Request-Id` |
| Exposed headers | `X-Request-Id`, `Retry-After` |
| Preflight cache | 1 hour |
| Cookies | not allowed |

Another origin gets 403 with the plain text `Invalid CORS request`.

## Recommended UI pattern

Call the API from the UI's server, not from the browser. Keep the credentials in an encrypted `httpOnly`, `secure`,
`sameSite` cookie, so that browser scripts never see the password. A Next.js client is in the
[repository README](../README.md#call-it-from-nextjs).

## What is never logged or returned

- Logs hold no names, emails, VPAs, account digits, payloads, passwords or exception messages. Records with such data
  override `toString`, Hibernate's SQL error logger is off and the JDBC driver is told not to include values in errors.
- Error responses hold no SQL, stack traces or the values sent.
- `LOG_LEVEL=DEBUG` removes these guarantees for library logging. Use it locally only.

## Secrets

| Secret | Where |
|---|---|
| Database, Kafka, owner hash | Render environment variables (`sync: false`), or `.env` locally |
| Kafka CA certificate | `KAFKA_CA_CERT`, or `ca.pem` locally |

`.env` and `ca.pem` are git-ignored, and `.dockerignore` keeps them out of images.

The Kafka user of the ledger may only read `spendsense.transactions` and the group `spendsense-ledger`.

## Not done yet

This setup is for a few trusted users. Before opening it to the public it needs token or session login, email
verification, password reset, login rate limiting, a way to connect a mailbox without sharing its password with the
operator, a privacy policy and data protection duties, and paid hosting.
