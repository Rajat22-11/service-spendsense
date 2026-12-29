# Spec Delta

## Purpose

Defines how accounts appear from bank events, how events without account digits find their card, and how users manage their own accounts and categories.

## ADDED Requirements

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
