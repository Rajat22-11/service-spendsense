# summary-statements Specification

## Purpose

Defines the stored card statements and the monthly summary, so that a user sees what they spent themselves, without friends' shares, transfers or repayments distorting it.

## Requirements

### Requirement: Store card statements
The system SHALL store each card statement with its period, total due, minimum due and due date, linked to the card when it can be identified.

#### Scenario: Statement stored
- **WHEN** a statement event for period `2026-11` arrives
- **THEN** the user's statement list shows its total due, minimum due and due date

#### Scenario: Nothing to pay
- **WHEN** a statement has a total due of 0.00
- **THEN** it is stored

### Requirement: Statements move no money
A card statement SHALL NOT change any total of the summary.

#### Scenario: Summary with a statement
- **WHEN** a statement is stored
- **THEN** the summary of every month is unchanged

### Requirement: List card statements
The system SHALL list the user's card statements in pages, newest first.

#### Scenario: Two periods
- **WHEN** statements for `2026-10` and `2026-11` exist
- **THEN** `2026-11` is listed first

### Requirement: Monthly spending
For a month, the summary SHALL give spent (the user's own share of `EXPENSE` rows), refunds (`REFUND` rows) and net spend (spent minus refunds). `IGNORED` rows are left out.

#### Scenario: Split expense
- **WHEN** the month has one expense of 900.00 with 500.00 in friends' shares
- **THEN** spent is `"400.00"`

#### Scenario: Refund
- **WHEN** the month has spent 400.00 and a refund of 150.00
- **THEN** net spend is `"250.00"`

#### Scenario: Ignored row
- **WHEN** an expense is set to `IGNORED`
- **THEN** it no longer counts

#### Scenario: Month boundary
- **WHEN** rows are dated 30 November and 1 December
- **THEN** each counts only in its own month

### Requirement: Monthly income
The summary SHALL give income as the `INCOME` rows of the month minus the settlements linked to those rows.

#### Scenario: Repayment is not income
- **WHEN** the month has a salary of 50000.00 and a credit of 300.00 of kind `INCOME` fully linked to a friend's repayment
- **THEN** income is `"50000.00"`

#### Scenario: Repayment linked to a transfer
- **WHEN** a repayment is linked to a credit of kind `TRANSFER`
- **THEN** income is not reduced by it

### Requirement: Transfers do not count
`TRANSFER` rows SHALL NOT count in spent, refunds, net spend, income or spend by category.

#### Scenario: Card bill payment
- **WHEN** the month has a card bill payment of 5000.00
- **THEN** none of those totals change

### Requirement: Spend by category
The summary SHALL break spent down by category, with one entry for rows without a category.

#### Scenario: Entries add up
- **WHEN** the month has expenses in two categories and one without
- **THEN** there are three entries and they add up to spent

### Requirement: Open work and money owed
The summary SHALL give the number of `NEW` rows in the month and the total friends owe now. The total adds up positive balances only and does not depend on the month.

#### Scenario: Rows to review
- **WHEN** the month has 3 `NEW` rows
- **THEN** the count is 3

#### Scenario: Mixed balances
- **WHEN** one friend's balance is 300.00 and another's is -100.00
- **THEN** the total friends owe is `"300.00"`

### Requirement: Empty month
The system SHALL return zero totals for a month without rows, and 400 for an invalid month.

#### Scenario: No rows
- **WHEN** the month has no rows
- **THEN** all monthly totals are `"0.00"` and the category list is empty

#### Scenario: Invalid month
- **WHEN** `month` is missing or is not a valid `yyyy-MM`
- **THEN** the response is 400

### Requirement: Investments are reported on their own
`INVESTMENT` rows SHALL NOT count in spent, refunds, net spend, income or spend by category. The summary SHALL give `invested` as the month's investment debits minus its investment credits, leaving out `IGNORED` rows.

#### Scenario: Money invested
- **WHEN** the month has an expense of 400.00 and an investment debit of 650.00
- **THEN** spent is `"400.00"` and invested is `"650.00"`

#### Scenario: Money taken out
- **WHEN** a month only has an investment credit of 100.00
- **THEN** invested is `"-100.00"` and income is `"0.00"`
