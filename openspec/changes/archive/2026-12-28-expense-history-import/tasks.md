# Tasks

Every task leaves `.\mvnw.cmd verify` green. All data in code and tests is fake. No real export, mapping file or converted output is committed.

## 1. Accounts

- [x] 1.1 Add `V2__accounts.sql` and the new `account` fields; verify `LedgerApplicationTest` passes (Flyway runs, entities validate)
- [x] 1.2 Add `CASH` to `Instrument` and reject it in events; proven by `EventImporterTest` (cash event saved as a failure, no account)
- [x] 1.3 Add `POST /api/accounts` and the opening balance fields to `PATCH`; proven by `TransactionApiTest` (cash account, digits rules, duplicate 409, event links to a created account, rename only still works) and `IsolationTest`, `SecurityTest`
- [x] 1.4 Add `balance` to account answers; proven by `TransactionApiTest` (opening date, ignored row, transfer and investment, card is null) and `IsolationTest`

## 2. Investment kind

- [x] 2.1 Add `INVESTMENT` to `Kind`; proven by `TransactionApiTest` (both directions, bank row can be changed) and `FriendBalanceTest` (split row 409)
- [x] 2.2 Add `invested` to the summary; proven by `SummaryTest` (debit, credit, ignored row, spent and income unchanged)

## 3. Import API

- [x] 3.1 Add source `IMPORT` and `POST /api/transactions/import` with validation and key check; proven by a new `ImportTest` (stored as `REVIEWED`, repeat adds nothing, invalid row stores nothing, limit, repeated key, edit and delete of an imported row)
- [x] 3.2 Add bank-row matching, the unmatched list and `dryRun`; proven by `ImportTest` (one to one, two equal payments, dry run stores nothing)
- [x] 3.3 Cover the endpoint in `IsolationTest` and `SecurityTest` (foreign account and category, another user's bank row never matches, login required)

## 4. Converter

- [x] 4.1 Add `scripts/history/` reading `pdftotext -table` output into rows, and stopping on unreadable ones; proven by `python -m unittest discover scripts/history` on fake text (wrapped description, page headers, both amount columns)
- [x] 4.2 Add the comparison with the yearly reports; proven by unit tests (match, one month differs)
- [x] 4.3 Add the kind and category rules, keys and the example mapping file; proven by unit tests (each kind rule, unmapped name, equal rows get different keys, same input gives same keys)
- [x] 4.4 Add sending with dry run by default, asking for the password; verify against the local service that a fake export imports, and that a second run adds nothing
- [x] 4.5 Run the converter on the owner's export, locally and without sending; verify every account and month matches, and the owner accepts the `TRANSFER` list and a sample of rows

## 5. Import and docs

- [x] 5.1 With the owner: back up the database, deploy, create accounts, create any category the owner wants to keep from the tracker with the existing `POST /api/categories` (and point the mapping file at it), set opening balances, dry run, then import; verify each account balance equals the export and a second run imports 0 rows
  - Done on 2026-12-28 from a local service against the Aiven database. The owner declined the backup. 3594 rows were stored and 4 matched bank rows already received. BOB and cash balances equal the export; HDFC differs only by the rows received from email. The second run was proven on a local database with the real file, not repeated on Aiven.
- [x] 5.2 Update `docs/api/README.md`, `docs/api/reference-data.md`, `docs/api/transactions.md`, `README.md`, `docs/05-service-architecture.md`, `docs/06-data-model.md`, `docs/08-business-rules.md`, `docs/12-development.md` and `docs/13-known-limits.md`; verify the examples against responses of the running service and that the links resolve
