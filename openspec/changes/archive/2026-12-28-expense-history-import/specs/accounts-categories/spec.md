# Spec Delta

## ADDED Requirements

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
