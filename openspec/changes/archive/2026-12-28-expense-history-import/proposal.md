# Proposal

## Why

The owner has an expense history from April 2024 to December 2026 in another tracker's PDF export, and wants it in the ledger. The ledger cannot take it today: accounts are created only by bank emails, so a cash account cannot exist, there is no opening balance, rows can only be added one at a time without protection against repeats, and money put into investments can only be counted as spending.

## What Changes

- Users can create accounts, including a new `CASH` instrument without last 4 digits.
- An account has an opening balance and date, and bank and cash accounts show their current balance.
- A new kind `INVESTMENT`, in either direction, counted neither as spending nor as income. The summary reports it as `invested`.
- A new bulk import endpoint that can be run again without creating duplicates, skips rows already received from email, and can be run without storing anything.
- A local converter that turns the PDF export into the import format, with the agreed mapping: `Return` and `Due` to `REFUND`, cashback to `INCOME`, moves between own accounts to `TRANSFER`, and the tracker's category names to the existing categories.

Not included: friend splits (all the expenses are the owner's own), yearly or per-account reports, carry-forward figures by month, and a UI. Daily cash entry stays `POST /api/transactions`.

## Capabilities

### New Capabilities

- `history-import`: bringing earlier expense records into the ledger in bulk, repeatably, and converting the PDF export into that form.

### Modified Capabilities

- `accounts-categories`: users create accounts, cash accounts exist, accounts have an opening balance and a current balance.
- `transactions`: the kind `INVESTMENT` exists, and rows can come from an import.
- `summary-statements`: investments are left out of spending and income and reported on their own.

The last three are defined by the change `ledger-rebuild`, which is not archived yet. `ledger-rebuild` has to be archived before this change.

## Impact

- Database: one migration, `V2`, on `account`.
- API: `POST /api/accounts`, `POST /api/transactions/import`, more fields on `PATCH /api/accounts/{id}` and in account answers, `invested` in the summary, and the new values `CASH`, `INVESTMENT` and `IMPORT`.
- Code: `account`, `transaction`, `summary` and `ingest` packages, and a new script folder `scripts/history/` (Python 3 and `pdftotext`, used only on the owner's computer).
- No new setting or service dependency.
- Docs: `docs/api/` (README, reference-data, transactions), `README.md`, `docs/05-service-architecture.md`, `docs/06-data-model.md`, `docs/08-business-rules.md`, `docs/12-development.md`, `docs/13-known-limits.md`.
