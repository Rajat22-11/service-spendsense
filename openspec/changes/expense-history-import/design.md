# Design

## Context

- `account.last4` is `NOT NULL` and `instrument` is text without a check constraint. Accounts are created only by `AccountService.resolve` from events.
- `txn` has `UNIQUE (user_id, dedupe_key)`. The key is null for manual rows. Edit and delete rules test for `source == BANK`, so any other source is treated like a manual row.
- The export is a PDF of about 3600 rows. `pdftotext -table` gives each dated row exactly one amount and an account, with descriptions and categories wrapped over following lines. Plain `-layout` mode scrambles rows and is not usable.
- The export's yearly reports give debits and credits for each account and month. They count transfers on both sides of the account, as the converted rows will.
- The export has opening balances that appear as no row.

## Goals / Non-Goals

**Goals:** an import that can be repeated and checked; no real data in the repository.

**Non-Goals:** reading other banks' or trackers' files; upload of files to the service; matching against hand-entered rows; monthly carry-forward and reports.

## Decisions

**Parse outside the service.** The converter is a Python 3 script in `scripts/history/` using only the standard library and `pdftotext`; the service takes JSON. A PDF parser in Java would put one tracker's layout into the service for a one-time job. If the tracker can export CSV or Excel, the reader of the script is replaced and nothing else changes.

**One import endpoint, not a loop over `POST /api/transactions`.** `POST /api/transactions/import` takes `{dryRun, rows[]}`. A loop cannot set a source or key, so a second run would duplicate every row. The answer is `{imported, alreadyImported, matchedBankRow, rows[{importKey, outcome, transactionId}], unmatchedBankTransactionIds}`.

**One request holds the whole history (limit 5000).** Bank-row matching is then decided in one pass, so one bank row can never skip two rows from two requests. It runs in one database transaction.

**Keys.** The stored key is `import:<importKey>`, a prefix that no event key uses. The converter makes `importKey` as a hash of date, account, direction, amount, description, note and the number of equal rows seen before it.

**Matching bank rows.** Date, amount and direction, not the account: the tracker files card payments under the bank's name. A skipped row is not stored and the bank row is not changed. The key check runs first, so a row imported earlier stays `ALREADY_IMPORTED`.

**`V2__accounts.sql`.** `last4` becomes nullable; add `opening_balance NUMERIC(14,2) NOT NULL DEFAULT 0` and `opening_date DATE`; add a unique index on `(user_id, bank, instrument)` where `last4 IS NULL`, because the existing constraint does not compare nulls. `source`, `kind` and `instrument` are text, so the new values need no migration. A placeholder such as `0000` was rejected: it would show as real digits.

**Accounts API.** `POST /api/accounts` takes `bank`, `instrument`, `last4`, `name`, `openingBalance`, `openingDate`. `PATCH /api/accounts/{id}` changes `name`, `openingBalance` and `openingDate`, each optional. The HDFC account already made by email keeps its id and gets its opening balance this way. A duplicate is answered with the existing `CONFLICT` code.

**Balance computed on read** with one grouped query over the user's rows. A stored running total would have to be kept right through every edit and event.

**Events cannot use `CASH`.** `Instrument` gains `CASH`, and event validation rejects it.

**Converter settings.** A local JSON file, outside the repository, maps account names to account ids, tracker categories to ledger categories, and lists the phrases that mark a move between own accounts (`Transfer`, `Converted To Cash`, `Converted To Online`, `Sent to bob`, `Cash To Online`). The repository holds an example with fake ids. Proposed mapping of the names that differ:

| Tracker | Ledger |
|---|---|
| Food and Dining | Food & Dining |
| Bills And Utilities | Utilities |
| Health, Fitness | Healthcare |
| Gifts And Donations | Donations & Charity (debit), Gifts Received (credit) |
| Vacation | Travel |
| Clothing, Electronics | Shopping |
| Beauty, Laundry | Personal Care |
| Stationery | Education |
| Misc | Other Expenses |
| Pocket Money | Other Income |

Names that already match are used as they are.

**Invested in the summary** uses the whole amount. Investment rows cannot be split.

## Risks / Trade-offs

- [The PDF layout is read wrongly] → the converter fails unless every account and month matches the yearly reports.
- [Totals match but a description or category is attached to the wrong row] → dry run, then the owner spot-checks the converted file.
- [A payment is dated differently by the bank and the tracker, and is stored twice] → the answer lists unmatched bank rows in the range for the owner to ignore or delete.
- [An unrelated bank row has the same date, amount and direction] → skipped rows are listed; the owner can add them by hand.
- [A transfer is not recognised and counts as spending or income] → the converter prints all `TRANSFER` rows, and the phrase list can be extended before importing.
- [A deleted imported row returns on the next run] → accepted; the import is meant to be run once, repeats are for failures.
- [About 3600 inserts in one request are slow on the hosted database] → about half a second a row on a distant database, so the converter waits up to 1 hour; a repeat is safe.

## Migration Plan

1. Archive `ledger-rebuild`.
2. Deploy. Flyway applies `V2`, which only adds and relaxes columns.
3. Create the missing accounts and set opening balances and dates.
4. Convert, dry run, review, import, compare each account balance with the export.

Rollback before an import: deploy the previous version; `V2` does not stop it from starting. Rollback after an import: the previous version cannot read `IMPORT`, `INVESTMENT`, `CASH` or a null `last4`, so first delete rows with source `IMPORT`, set other `INVESTMENT` rows back to another kind and remove cash accounts. Take a database backup before the import.
