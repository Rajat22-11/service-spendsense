# api-support Specification

## Purpose

Defines what a UI can rely on when it calls the ledger (errors it can act on, browser access, request ids) and what the person running the service can read in the logs.

## Requirements

### Requirement: Error format
The system SHALL answer every error as `application/problem+json` with `status`, `detail`, `instance`, `code` and `requestId`, except the refusal of a browser origin that is not allowed. `detail` is a sentence that can be shown to the user. An error MUST NOT expose SQL, stack traces, constraint names or another user's data.

#### Scenario: Missing login
- **WHEN** a request has no credentials
- **THEN** the 401 response has the same problem format, with code `LOGIN_REQUIRED`

#### Scenario: Error outside the controllers
- **WHEN** a request is refused before it reaches a controller, such as an unknown path or a method that is not supported
- **THEN** the response has the same problem format

#### Scenario: Unexpected error
- **WHEN** the service fails for a reason it does not know
- **THEN** the response is 500 with code `UNEXPECTED_ERROR` and a `requestId` that is also in the log

#### Scenario: Refused browser origin
- **WHEN** a request comes from a browser origin that is not allowed
- **THEN** the response is 403 without CORS headers, and its body need not be a problem

### Requirement: Stable reason codes
The system SHALL give each reason for an error its own `code`, as listed in design.md. A `code` does not change when the wording of `detail` changes.

#### Scenario: Two conflicts on one endpoint
- **WHEN** one change of a row fails because its version is stale and another because the row is split
- **THEN** both answers are 409, with codes `STALE_VERSION` and `ROW_IS_SPLIT`

#### Scenario: Name already used
- **WHEN** a friend or category is added with a name the user already has
- **THEN** the response is 409 with code `NAME_TAKEN`

#### Scenario: Data of another user
- **WHEN** a request names a row of another user
- **THEN** the answer is the same 404 with code `NOT_FOUND` as for a row that does not exist

### Requirement: Invalid input names the field
The system SHALL answer invalid input with 400 and an `errors` object that maps each invalid field or parameter to its reason. The reason MUST NOT repeat the value sent.

#### Scenario: Body fails validation
- **WHEN** a body has two invalid fields
- **THEN** the code is `VALIDATION_FAILED` and `errors` names both

#### Scenario: Wrong type or unknown value
- **WHEN** a body has text where a number is expected, or an enum value that does not exist
- **THEN** `errors` names that field, and for an enum lists the allowed values

#### Scenario: Element of a list
- **WHEN** the second share of a split has an amount that is not above 0
- **THEN** `errors` names the element and the field, such as `[1].amount`

#### Scenario: Invalid or missing parameter
- **WHEN** `month` is missing or is not a month
- **THEN** the code is `INVALID_PARAMETER` and `errors` names `month`

#### Scenario: Unreadable body
- **WHEN** the body is not JSON
- **THEN** the code is `MALFORMED_BODY`

### Requirement: Login errors can be told apart from outages
The system SHALL answer failed credentials with 401 and code `LOGIN_FAILED`, the same for an unknown email, a wrong password and an inactive user. It MUST NOT answer 401 because the database is unavailable.

#### Scenario: Inactive user
- **WHEN** an inactive user logs in with the right password
- **THEN** the answer is the same as for a wrong password

#### Scenario: Database unavailable during login
- **WHEN** a request with valid credentials arrives while the database is unavailable
- **THEN** the response is 503, not 401

#### Scenario: No browser dialog
- **WHEN** a browser receives a 401
- **THEN** the response does not make the browser open its own login dialog

### Requirement: Outages are temporary errors
The system SHALL answer 503 with code `SERVICE_UNAVAILABLE` and a `Retry-After` header when the database is unavailable, within about 10 seconds.

#### Scenario: Outage and recovery
- **WHEN** the database is unavailable and then returns
- **THEN** requests get 503 during the outage and succeed afterwards without a restart

### Requirement: One allowed browser origin
The system SHALL allow cross-origin requests only from the origin in `APP_CORS_ORIGIN`, and from none when it is not set. A script from that origin can read `X-Request-Id` and `Retry-After`.

#### Scenario: Configured origin
- **WHEN** a preflight request comes from the configured origin
- **THEN** it is allowed without credentials, and the browser may remember the answer for an hour

#### Scenario: Another origin
- **WHEN** a preflight request comes from any other origin
- **THEN** it is rejected

#### Scenario: Error for a browser
- **WHEN** a request from the configured origin ends in 401, 409 or 503
- **THEN** the response carries the CORS headers, so the UI can read the reason

### Requirement: Request id
The system SHALL give every request an id, return it in `X-Request-Id`, and write it on every log line of that request. An id sent by the caller is used when it has 8 to 64 letters, digits or hyphens; otherwise the system makes one.

#### Scenario: Id from the UI
- **WHEN** a request carries a valid `X-Request-Id`
- **THEN** the response and the log lines carry the same id

#### Scenario: Unsafe id
- **WHEN** the id sent holds a line break or is too long
- **THEN** a new id is used and the sent one is not logged

### Requirement: Request log
The system SHALL log one line for each API request with method, route pattern, status, error code, duration and the id of the logged-in user. It MUST NOT log the query string, headers or bodies. Health checks are not logged at the normal level.

#### Scenario: Rejected change
- **WHEN** a change of a row is rejected as stale
- **THEN** the line has the route `/api/transactions/{id}`, status 409 and code `STALE_VERSION`

#### Scenario: Unknown path
- **WHEN** the path matches no route
- **THEN** the line says so and does not repeat the path

### Requirement: Work and failures can be followed in the log
The system SHALL log each consumed event with its outcome (stored, already stored or failed), each failed login, and each change to users, passwords and mailboxes, by id only. An unexpected error is logged with its types and the place in the service's own code where it happened.

#### Scenario: Event stored
- **WHEN** an event is stored
- **THEN** one line gives the outcome, event type, topic, partition and offset

#### Scenario: Failed login
- **WHEN** a login fails
- **THEN** a warning is logged without the email
