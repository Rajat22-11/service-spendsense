# Spec Delta

## MODIFIED Requirements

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

### Requirement: Work and failures can be followed in the log
The system SHALL log each consumed event with its outcome (stored, already stored or failed), each failed login, and each change to users, passwords and mailboxes, by id only. An unexpected error is logged with its types and the place in the service's own code where it happened.

#### Scenario: Event stored
- **WHEN** an event is stored
- **THEN** one line gives the outcome, event type, topic, partition and offset

#### Scenario: Failed login
- **WHEN** a login fails
- **THEN** a warning is logged without the email
