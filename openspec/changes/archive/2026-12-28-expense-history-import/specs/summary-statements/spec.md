# Spec Delta

## ADDED Requirements

### Requirement: Investments are reported on their own
`INVESTMENT` rows SHALL NOT count in spent, refunds, net spend, income or spend by category. The summary SHALL give `invested` as the month's investment debits minus its investment credits, leaving out `IGNORED` rows.

#### Scenario: Money invested
- **WHEN** the month has an expense of 400.00 and an investment debit of 650.00
- **THEN** spent is `"400.00"` and invested is `"650.00"`

#### Scenario: Money taken out
- **WHEN** a month only has an investment credit of 100.00
- **THEN** invested is `"-100.00"` and income is `"0.00"`
