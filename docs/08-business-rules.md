# Business rules

## Transactions

### Kind and direction

| Kind | Meaning | Allowed direction |
|---|---|---|
| `EXPENSE` | money spent | `DEBIT` |
| `INCOME` | money earned | `CREDIT` |
| `REFUND` | money returned for a purchase | `CREDIT` |
| `TRANSFER` | between the user's own accounts; counts nowhere | either |
| `INVESTMENT` | put into or taken out of investments; neither spending nor income | either |

### Status

```mermaid
stateDiagram-v2
    [*] --> NEW: bank event
    [*] --> REVIEWED: manual entry or import
    NEW --> REVIEWED: user, or a repayment is linked
    NEW --> IGNORED: user
    REVIEWED --> IGNORED: user
    IGNORED --> REVIEWED: user
```

A row cannot be set back to `NEW`.

### What can be changed

| | Bank row | Manual or imported row |
|---|---|---|
| `category`, `note`, `kind`, `status` | yes | yes |
| `amount`, `direction`, `txnDate`, `accountId`, counterparty, `referenceNo` | no (`BANK_FACT_READ_ONLY`) | yes |
| Delete | no (`BANK_ROW_NOT_DELETABLE`) | yes, unless repayments are linked |

`PATCH` leaves out or `null` means "unchanged". An empty `note` removes the note. A category or account can be replaced
but not removed. Deleting a manual row also deletes its splits.

A UPI payment to yourself, or to pay your own card, arrives as `SPEND` and is stored as `EXPENSE`. Change it to `TRANSFER`
during review.

## Import

`POST /api/transactions/import` stores earlier records. A row is skipped when its `importKey` is already stored, or when
a bank row has the same date, amount and direction. The account is not compared, and one bank row skips one row at most.
Hand-entered rows are not compared. A deleted imported row is stored again by the next run. Imported rows get no suggested
category. The [converter](12-development.md#import-the-tracker-export) prepares the rows from the tracker's export.

## Suggested category

A new row without a category copies it from the latest `REVIEWED` row of the same user:

1. with the same counterparty VPA, unless the VPA is masked (contains `*`), because different people can share a mask;
2. otherwise with the same counterparty name.

This applies to bank rows and manual rows. The row stays `NEW` for bank events, so the suggestion is seen in review. The
category's kind is not compared with the row's kind.

## Default categories

Every new user gets their own copy, 21 in total:

- **Expense:** Food & Dining, Groceries, Transportation, Housing, Utilities, Healthcare, Shopping, Entertainment,
  Education, Personal Care, Insurance, Subscriptions, Travel, Taxes, Donations & Charity, Other Expenses
- **Income:** Salary & Wages, Business Income, Investments, Gifts Received, Other Income

## Accounts

Accounts are created by events, or by the user with `POST /api/accounts`. Events never name a cash account. Create a bank
account with its real digits, so that later events use it.

- An event **with** `last4` uses the account matching (bank, instrument, last4), and creates it if absent. The default name
  is bank, then card product or `Account` or `Credit card`, then the digits: `HDFC Pixel Play 1234`.
- An event **without** `last4` (card bill payment, statement) uses the user's only credit card whose product name matches.
  Names match ignoring case when either is a prefix of the other, because the bank writes both `PIXEL` and `Pixel Play`.
  With no match or several, the account stays empty. The event is stored anyway.

### Balance of an account

```text
balance = openingBalance + credits - debits
```

Counted are the account's rows dated on or after `openingDate` (all rows without one), except `IGNORED` ones. Every kind
counts, also `TRANSFER` and `INVESTMENT`. A credit card has no balance.

## Friends, splits and settlements

### Splits

`PUT /api/transactions/{id}/splits` replaces all shares of a row.

- Only an `EXPENSE` can be split (bank or manual).
- Each friend appears once, and the shares add up to at most the amount.
- `myShare = amount - sum(shares)`.
- While split, a row cannot stop being an `EXPENSE` or drop below the sum of its shares (`ROW_IS_SPLIT`).

### Settlements

A settlement records that a friend paid you back.

- Without `txnId`: cash or any payment the ledger did not see.
- With `txnId`: linked to a `CREDIT` row. The linked settlements of a row never exceed its amount, and each friend is
  linked to a row once. Linking marks the row `REVIEWED`.
- A row with settlements keeps direction `CREDIT` and an amount at least their sum (`ROW_HAS_REPAYMENTS`).

### Balance

```text
balance = all shares of the friend - all settlements of the friend
```

Positive: the friend owes you. Negative: you owe the friend.

Example: Meera has a share of 300.00 and then pays 350.00 in cash. The balance is `-50.00`.

## Monthly summary

`GET /api/summary?month=yyyy-MM` covers rows with `txnDate` in that month, except `IGNORED` ones.

| Field | Definition |
|---|---|
| `spent` | sum of `EXPENSE` amounts minus friends' shares |
| `refunds` | sum of `REFUND` amounts |
| `netSpend` | `spent - refunds` |
| `income` | sum of `INCOME` amounts minus settlements linked to those rows |
| `invested` | `INVESTMENT` debits minus `INVESTMENT` credits; negative if more was taken out |
| `byCategory` | own share of expenses per category, largest first; `null` id and name for uncategorised |
| `newCount` | rows of the month still `NEW` |
| `friendsOwe` | sum of positive balances **as of now**, whatever the month |

`TRANSFER` rows are in none of the money totals, and `INVESTMENT` rows only in `invested`. Refunds are not subtracted per category.

The subtraction of settlements stops repayments from being counted as income. A UPI credit from a friend arrives as
`INCOME`; once linked, it no longer adds to `income`.

## Card statements

Stored with period, total due, minimum due and due date. They change no account balance and appear in no summary.
