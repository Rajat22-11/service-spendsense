# accounts-categories Specification

## Purpose

Defines how accounts appear from bank events, how events without account digits find their card, and how users manage their own accounts and categories.

## Requirements

### Requirement: Accounts from events
The system SHALL link an event with `last4` to the user's account with the same bank, instrument and `last4`, creating the account when it does not exist.

#### Scenario: First event
- **WHEN** the first event for a bank account ending 5678 arrives
- **THEN** one account is created with a readable default name and the row is linked to it

#### Scenario: Next event
- **WHEN** another event for the same bank, instrument and digits arrives
- **THEN** it is linked to the same account and no account is added

#### Scenario: Same digits on another instrument
- **WHEN** a credit card and a bank account of the same bank share the same last 4 digits
- **THEN** they are two accounts

#### Scenario: Same digits for two users
- **WHEN** two users have events with the same bank, instrument and digits
- **THEN** each user has their own account

### Requirement: Card events without digits
The system SHALL link an event without `last4` to the user's only credit card whose product name matches, and otherwise leave the account empty. Names match, ignoring case, when either is a prefix of the other.

#### Scenario: One matching card
- **WHEN** a bill payment for `Pixel Play` arrives and the user's only matching card has product `PIXEL`
- **THEN** the row is linked to that card

#### Scenario: Two matching cards
- **WHEN** two of the user's cards match the product name
- **THEN** the row is stored without an account

#### Scenario: No matching card
- **WHEN** no card matches, or the event has no product name
- **THEN** the row is stored without an account and no failure is saved

### Requirement: List and rename accounts
The system SHALL let users list and rename their accounts.

#### Scenario: Rename survives new events
- **WHEN** a user renames an account and another event for it arrives
- **THEN** the account keeps the user's name

### Requirement: Manage categories
The system SHALL let users list, add and rename their categories. A category has a name and a kind, `EXPENSE` or `INCOME`, and names are unique per user.

#### Scenario: Add
- **WHEN** a user adds a category with a new name
- **THEN** the response is 201 and the category can be set on their rows

#### Scenario: Name already used
- **WHEN** a user adds or renames a category to a name they already have
- **THEN** the response is 409

#### Scenario: Same name for two users
- **WHEN** two users each add a category named `Pets`
- **THEN** both are stored

### Requirement: Create accounts
The system SHALL let users create an account with a bank, an instrument, a name and last 4 digits. The digits are required for `BANK_ACCOUNT` and `CREDIT_CARD` and refused for `CASH`.

#### Scenario: Cash account
- **WHEN** a user creates a `CASH` account without digits
- **THEN** the response is 201 and rows can be added to it

#### Scenario: Created before the first email
- **WHEN** a user creates a bank account and an event with the same bank, instrument and digits arrives later
- **THEN** the event's row is linked to that account

#### Scenario: Account exists
- **WHEN** a user creates an account with the bank, instrument and digits of one they have
- **THEN** the response is 409

#### Scenario: Digits missing
- **WHEN** a bank account is created without 4 digits
- **THEN** the response is 400

### Requirement: Cash never comes from an event
The system SHALL reject an event whose instrument is `CASH`.

#### Scenario: Cash event
- **WHEN** an event with instrument `CASH` arrives
- **THEN** it is saved as an ingestion failure and no row or account is created

### Requirement: Opening balance and current balance
A user SHALL be able to set an account's opening balance and opening date. The balance of a bank or cash account is the opening balance plus its credits minus its debits, leaving out `IGNORED` rows and rows before the opening date. A credit card has no balance.

#### Scenario: Balance
- **WHEN** an account with an opening balance of 1000.00 has a later debit of 300.00 and a credit of 50.00
- **THEN** its balance is `"750.00"`

#### Scenario: Transfer and investment
- **WHEN** the account has a transfer or investment debit
- **THEN** the balance falls by its amount

#### Scenario: No opening balance set
- **WHEN** an account has no opening balance or date
- **THEN** the balance counts from zero over all its rows

#### Scenario: Credit card
- **WHEN** a credit card is returned
- **THEN** its balance is null
