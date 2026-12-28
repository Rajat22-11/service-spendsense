# friend-splits Specification

## Purpose

Defines how a user shares expenses with friends, records repayments, and sees who owes what. Friends are names owned by the user and have no login.

## Requirements

### Requirement: Manage friends
The system SHALL let users add, rename and deactivate friends, and list them with their balances. Names are unique per user.

#### Scenario: Name already used
- **WHEN** a user adds a friend with a name they already have
- **THEN** the response is 409

#### Scenario: Deactivated friend
- **WHEN** a user deactivates a friend
- **THEN** the friend's shares, settlements and balance are kept

### Requirement: Split an expense
The system SHALL let users replace all shares of an `EXPENSE` in one request. The user's own share is the amount minus the sum of the shares.

#### Scenario: Split
- **WHEN** an expense of 900.00 is split with shares 300.00 and 200.00
- **THEN** both shares are stored and the user's share is 400.00

#### Scenario: Replace
- **WHEN** new shares are sent for a split expense
- **THEN** only the new shares remain

#### Scenario: Clear
- **WHEN** an empty list is sent
- **THEN** the expense has no shares and the user's share is the full amount

#### Scenario: Whole amount for friends
- **WHEN** the shares add up to exactly the amount
- **THEN** they are stored and the user's share is 0.00

### Requirement: Split limits
The system SHALL reject shares that break a rule and leave the existing shares unchanged.

#### Scenario: More than the amount
- **WHEN** the shares add up to more than the amount
- **THEN** the response is 409

#### Scenario: Not an expense
- **WHEN** the row's kind is not `EXPENSE`
- **THEN** the response is 409

#### Scenario: Friend listed twice
- **WHEN** a friend appears twice in the request
- **THEN** the response is 400

#### Scenario: Share not above 0
- **WHEN** a share is 0 or negative
- **THEN** the response is 400

### Requirement: Split rows stay expenses
The system SHALL reject changing the kind of a split row away from `EXPENSE`.

#### Scenario: Change the kind of a split row
- **WHEN** a user sets kind `TRANSFER` on a row that has shares
- **THEN** the response is 409 and the row is unchanged

### Requirement: Record a repayment
The system SHALL let users record a friend's repayment by hand, or linked to one of their `CREDIT` rows.

#### Scenario: Cash repayment
- **WHEN** a user records 300.00 from a friend without a row
- **THEN** the friend's balance falls by 300.00

#### Scenario: Linked repayment
- **WHEN** a user links a repayment to a `NEW` credit row
- **THEN** the settlement is stored and the row becomes `REVIEWED`

#### Scenario: Linked to a debit
- **WHEN** a user links a repayment to a `DEBIT` row
- **THEN** the response is 409 and nothing is stored

### Requirement: Linked repayments fit the row
The system SHALL keep the sum of settlements linked to one row at or below its amount, also when requests arrive at the same time. A friend is linked to a row at most once.

#### Scenario: Two friends in one credit
- **WHEN** a credit of 500.00 is linked to repayments of 300.00 and 200.00 from two friends
- **THEN** both are stored

#### Scenario: Over-linking
- **WHEN** a further repayment would take the sum above the amount
- **THEN** the response is 409 and nothing is stored

#### Scenario: Two requests at once
- **WHEN** two requests that fit alone but not together arrive at the same time
- **THEN** exactly one is stored

#### Scenario: Same friend twice
- **WHEN** a second repayment from the same friend is linked to the same row
- **THEN** the response is 409

### Requirement: Undo a repayment
The system SHALL let users delete a settlement.

#### Scenario: Delete
- **WHEN** a user deletes a settlement of 300.00
- **THEN** the friend's balance rises by 300.00 and a linked row keeps its status

### Requirement: Balance
A friend's balance SHALL be the sum of their shares minus the sum of their settlements. A negative balance means the user owes the friend.

#### Scenario: Friend owes
- **WHEN** a friend has shares of 500.00 and settlements of 200.00
- **THEN** the balance is `"300.00"`

#### Scenario: Friend paid too much
- **WHEN** a friend has shares of 500.00 and settlements of 600.00
- **THEN** the balance is `"-100.00"`

### Requirement: Friend history
The system SHALL list a friend's shares and settlements, newest first.

#### Scenario: Mixed history
- **WHEN** a friend has shares and settlements on different dates
- **THEN** the history shows both kinds in one list ordered by date
