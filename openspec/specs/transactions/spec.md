# transactions Specification

## Purpose

Defines how users see, review and correct their bank rows, enter cash rows by hand, and get a category suggested from earlier reviews.

## Requirements

### Requirement: List transactions
The system SHALL list the user's transactions in pages, newest first, with optional filters `month`, `status`, `kind`, `accountId` and `categoryId`. A month covers transaction dates, not the time of arrival.

#### Scenario: Combined filters
- **WHEN** a user requests `month=2026-12&status=NEW&kind=EXPENSE`
- **THEN** only their new expenses dated in December 2026 are returned

#### Scenario: Invalid month
- **WHEN** `month` is not a valid `yyyy-MM`
- **THEN** the response is 400

### Requirement: Transaction detail
The system SHALL return one transaction with its splits, the user's share and its `version`.

#### Scenario: Split expense
- **WHEN** an expense of 900.00 has shares of 300.00 and 200.00
- **THEN** the detail shows both shares and `myShare` `"400.00"`

### Requirement: Money as strings
The system SHALL send and accept amounts as strings with at most 2 decimals.

#### Scenario: Response
- **WHEN** a transaction of 1234.1 is returned
- **THEN** its amount is the string `"1234.10"`

### Requirement: Review a row
The system SHALL let users set category, note, kind and status of their rows. Status can be set to `REVIEWED` or `IGNORED`.

#### Scenario: Review a bank row
- **WHEN** a user sets a category, a note and status `REVIEWED`
- **THEN** the row keeps those values and its amount, date, direction and reference are unchanged

#### Scenario: Back to new
- **WHEN** a user sets status `NEW`
- **THEN** the response is 400

#### Scenario: Field left out
- **WHEN** a change does not mention a field
- **THEN** that field keeps its value

### Requirement: Bank facts are read-only
The system SHALL reject a change to the amount, date, direction or reference of a bank row.

#### Scenario: Change the amount of a bank row
- **WHEN** a user sends a new amount for a bank row
- **THEN** the response is 409 and the row is unchanged

### Requirement: Kind agrees with direction
The system SHALL allow `EXPENSE` only on a `DEBIT` and `INCOME` or `REFUND` only on a `CREDIT`. `TRANSFER` and `INVESTMENT` are allowed on both.

#### Scenario: Credit marked as expense
- **WHEN** a user sets kind `EXPENSE` on a `CREDIT` row
- **THEN** the response is 400 and the row is unchanged

#### Scenario: Card payment by UPI
- **WHEN** a user changes a UPI debit from `EXPENSE` to `TRANSFER`
- **THEN** the change is stored

#### Scenario: Money put into a fund
- **WHEN** a user changes a bank debit from `EXPENSE` to `INVESTMENT`
- **THEN** the change is stored

#### Scenario: Split row marked as investment
- **WHEN** a user changes the kind of a split expense to `INVESTMENT`
- **THEN** the response is 409 and the row is unchanged

### Requirement: Manual rows
The system SHALL let users create, fully edit and delete manual rows. A manual row starts as `REVIEWED`.

#### Scenario: Cash expense
- **WHEN** a user posts a cash expense with amount, date, direction and kind
- **THEN** the response is 201 and the row has source `MANUAL` and status `REVIEWED`

#### Scenario: Correct the amount
- **WHEN** a user changes the amount and date of a manual row
- **THEN** the new values are stored

#### Scenario: Amount not above 0
- **WHEN** a manual row is sent with amount `"0"`
- **THEN** the response is 400

### Requirement: Edits keep splits and settlements valid
The system SHALL reject an edit or deletion of a manual row that would leave its shares or linked settlements above its amount, or without a row they fit.

#### Scenario: Amount below the shares
- **WHEN** the amount of a split manual expense is lowered below the sum of its shares
- **THEN** the response is 409 and the row is unchanged

#### Scenario: Delete a row with a linked settlement
- **WHEN** a user deletes a manual credit that has a linked settlement
- **THEN** the response is 409 and both remain

#### Scenario: Delete a split row
- **WHEN** a user deletes a split manual expense
- **THEN** the row and its shares are gone

### Requirement: Bank rows are not deleted
The system SHALL reject the deletion of a bank row.

#### Scenario: Delete a bank row
- **WHEN** a user deletes a bank row
- **THEN** the response is 409 and the row stays

### Requirement: Stale changes are rejected
A change to a transaction SHALL carry the `version` it is based on, and the system SHALL reject it when the row has changed since.

#### Scenario: Two edits from the same version
- **WHEN** two changes are sent with the same `version`
- **THEN** the first is stored and the second gets 409

#### Scenario: Version missing
- **WHEN** a change has no `version`
- **THEN** the response is 400

### Requirement: Suggested category
The system SHALL give a new row without a category the category of the user's latest `REVIEWED` row with the same VPA, or else with the same counterparty name. A masked VPA, one containing `*`, is never matched.

#### Scenario: Same VPA
- **WHEN** a new row has the VPA of a reviewed row with category Groceries
- **THEN** the new row has category Groceries and status `NEW`

#### Scenario: Name when the VPA is unknown
- **WHEN** no reviewed row has the same VPA and one has the same name
- **THEN** the category is copied from the row with the same name

#### Scenario: Masked VPA
- **WHEN** a new row and a reviewed row share the VPA `****0000@okbank` and have different names
- **THEN** no category is copied

#### Scenario: Another user's rows
- **WHEN** only another user has a reviewed row with the same VPA
- **THEN** no category is copied

#### Scenario: Rows not reviewed
- **WHEN** the only matching rows are `NEW` or `IGNORED`
- **THEN** no category is copied

### Requirement: Imported rows are the user's own
The system SHALL let users edit and delete an imported row as they can a manual one.

#### Scenario: Correct an imported row
- **WHEN** a user changes the amount of an imported row
- **THEN** the new amount is stored and the source stays `IMPORT`

#### Scenario: Delete an imported row
- **WHEN** a user deletes an imported row without repayments
- **THEN** the row is gone
