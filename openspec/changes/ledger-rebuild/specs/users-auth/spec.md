# Spec Delta

## Purpose

Defines who can use the ledger, how they log in, how each user's data stays separate from every other user's, and what must never appear in responses or logs.

## ADDED Requirements

### Requirement: Login on every request
The system SHALL require HTTP Basic login (email and password) on every endpoint except `/actuator/health` and sign-up. Email matching ignores case.

#### Scenario: No credentials
- **WHEN** a request to a protected endpoint has no credentials
- **THEN** the response is 401

#### Scenario: Wrong password
- **WHEN** a request has a known email and a wrong password
- **THEN** the response is 401

#### Scenario: Email in another case
- **WHEN** a user stored as `asha@example.test` logs in as `Asha@Example.test` with the right password
- **THEN** the login succeeds

#### Scenario: Health is open
- **WHEN** `/actuator/health` is requested without credentials
- **THEN** the response gives the health status without component details

### Requirement: Inactive users cannot log in
The system SHALL reject the login of an inactive user.

#### Scenario: Deactivated user
- **WHEN** an admin has deactivated a user and that user sends the right credentials
- **THEN** the response is 401

#### Scenario: Reactivated user
- **WHEN** an admin activates the user again
- **THEN** the user can log in and sees their earlier data

### Requirement: Password storage
The system SHALL store passwords only as BCrypt hashes and MUST NOT return a password or hash in any response.

#### Scenario: Stored form
- **WHEN** a user is created with a password
- **THEN** the stored value is a BCrypt hash that verifies against the password

#### Scenario: Profile response
- **WHEN** a user requests `GET /api/me`
- **THEN** the response holds the profile and no password or hash

#### Scenario: Password too long for BCrypt
- **WHEN** a new password is blank or longer than 72 bytes
- **THEN** the response is 400 and nothing is stored

### Requirement: Unique email
The system SHALL allow one user per email address, ignoring case.

#### Scenario: Same email in another case
- **WHEN** `asha@example.test` exists and someone signs up as `ASHA@example.test`
- **THEN** the response is 409 and no user is created

### Requirement: Data belongs to one user
The system SHALL scope every read and write to the logged-in user. Another user's id in a path or body MUST be answered with 404, the same as an id that does not exist.

#### Scenario: Another user's id in the path
- **WHEN** user B requests, changes or deletes a record of user A by its id
- **THEN** the response is 404 and the record is unchanged

#### Scenario: Another user's id in the body
- **WHEN** user B sends a category, account, friend or transaction id of user A in a request body
- **THEN** the response is 404 and nothing is stored

#### Scenario: Lists
- **WHEN** user B requests any list or the summary
- **THEN** it contains only data of user B

#### Scenario: Indistinguishable answers
- **WHEN** user B requests an id of user A and an id that does not exist
- **THEN** both responses have the same status and the same kind of body

### Requirement: Acting user comes from the login
The system SHALL take the acting user only from the login. Only admin endpoints accept a user id, and there it names the user being managed.

#### Scenario: User id sent by the client
- **WHEN** a request to a non-admin endpoint carries a `userId` parameter or field naming another user
- **THEN** it has no effect and the data of the logged-in user is used

### Requirement: First admin
On start with no users, the system SHALL create an `ADMIN` from `APP_OWNER_EMAIL` and `APP_OWNER_PASSWORD_HASH`, owning mailbox `APP_OWNER_MAILBOX_ID` (default `primary`), before any event is consumed.

#### Scenario: Empty database
- **WHEN** the system starts with no users and both values set
- **THEN** one active admin exists, owns the configured mailbox and has the default categories

#### Scenario: Events already waiting
- **WHEN** the system starts for the first time and events for the owner's mailbox are already on the topic
- **THEN** they are stored for the owner and none fails with `UNKNOWN_MAILBOX`

#### Scenario: Later start
- **WHEN** the system starts and at least one user exists
- **THEN** no user is created or changed

#### Scenario: Values missing
- **WHEN** the system starts with no users and a value is missing
- **THEN** startup fails with a message naming the missing variable

### Requirement: Default categories for a new user
The system SHALL give each new user their own copy of the default categories.

#### Scenario: Two users
- **WHEN** a user renames one of their default categories
- **THEN** the categories of other users are unchanged

### Requirement: Sign-up
The system SHALL create a `USER` through `POST /api/auth/register` only when `APP_REGISTRATION_ENABLED` is true. It is off by default.

#### Scenario: Off by default
- **WHEN** the setting is absent and someone calls the endpoint
- **THEN** the response is 404 and no user is created

#### Scenario: Turned on
- **WHEN** the setting is true and a valid email, password and display name are sent
- **THEN** the response is 201 and the new user can log in

#### Scenario: Role in the request
- **WHEN** the sign-up body asks for role `ADMIN`
- **THEN** the created user has role `USER`

### Requirement: Change password
The system SHALL let users change their own password when they send the current one.

#### Scenario: Right current password
- **WHEN** a user sends their current password and a valid new one
- **THEN** the new password works for login and the old one does not

#### Scenario: Wrong current password
- **WHEN** the current password is wrong
- **THEN** the response is 400 and the password is unchanged

### Requirement: Delete own account
The system SHALL let users delete their account together with all of its data, including saved failures for their mailboxes.

#### Scenario: Everything is removed
- **WHEN** a user with accounts, categories, transactions, friends, splits, settlements, statements, mailboxes and saved failures calls `DELETE /api/me`
- **THEN** none of those records remain and the login no longer works

#### Scenario: Other users
- **WHEN** a user deletes their account
- **THEN** the data of every other user is unchanged

### Requirement: Admin role
The system SHALL allow `/api/admin/**` only to users with role `ADMIN`.

#### Scenario: Normal user
- **WHEN** a logged-in `USER` calls an admin endpoint
- **THEN** the response is 403

### Requirement: Admin manages users
The system SHALL let an admin list users and activate or deactivate them.

#### Scenario: List
- **WHEN** an admin requests `GET /api/admin/users`
- **THEN** the response lists users without password hashes

#### Scenario: Deactivate
- **WHEN** an admin sends `active: false` for a user
- **THEN** that user is inactive and their data is kept

### Requirement: Admin maps mailboxes
The system SHALL let an admin list mailboxes, map a mailbox id to one user, and remove a mapping. A mailbox id belongs to at most one user.

#### Scenario: Map a mailbox
- **WHEN** an admin maps mailbox `second` to a user
- **THEN** later events with `source.mailboxId` `second` are stored for that user

#### Scenario: Already mapped
- **WHEN** an admin maps a mailbox id that is already mapped
- **THEN** the response is 409 and the mapping is unchanged

#### Scenario: Remove a mapping
- **WHEN** an admin removes a mapping
- **THEN** stored transactions stay, and later events for that mailbox are saved as `UNKNOWN_MAILBOX` failures

### Requirement: One allowed browser origin
The system SHALL allow cross-origin requests only from the origin in `APP_CORS_ORIGIN`, and from none when it is not set.

#### Scenario: Configured origin
- **WHEN** a preflight request comes from the configured origin
- **THEN** it is allowed without credentials

#### Scenario: Another origin
- **WHEN** a preflight request comes from any other origin
- **THEN** it is rejected

### Requirement: Error format
The system SHALL answer errors as `application/problem+json`: 400 for invalid input, 401, 403, 404, and 409 for a conflict with stored data. An error MUST NOT expose SQL, stack traces or another user's data.

#### Scenario: Invalid input
- **WHEN** a request body fails validation
- **THEN** the response is a 400 problem naming the invalid fields

#### Scenario: Missing login
- **WHEN** a request has no credentials
- **THEN** the 401 response has the same problem format

### Requirement: Private data stays out of logs
The system MUST NOT log names, emails, VPAs, account digits, event payloads or credentials.

#### Scenario: Normal and failing work
- **WHEN** events are stored, an event is rejected, a database constraint is violated and a login fails
- **THEN** the logs contain none of those values
