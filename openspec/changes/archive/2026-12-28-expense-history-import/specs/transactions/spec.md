# Spec Delta

## MODIFIED Requirements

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

## ADDED Requirements

### Requirement: Imported rows are the user's own
The system SHALL let users edit and delete an imported row as they can a manual one.

#### Scenario: Correct an imported row
- **WHEN** a user changes the amount of an imported row
- **THEN** the new amount is stored and the source stays `IMPORT`

#### Scenario: Delete an imported row
- **WHEN** a user deletes an imported row without repayments
- **THEN** the row is gone
