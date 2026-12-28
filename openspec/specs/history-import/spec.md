# history-import Specification

## Purpose

Lets a user bring earlier expense records into the ledger in bulk, safely repeatable, and turns the export of the previous tracker into those records.

## Requirements

### Requirement: Bulk import
The system SHALL store up to 5000 rows of the user's own in one request, each with an import key. Imported rows have source `IMPORT` and status `REVIEWED`. The request is stored completely or not at all.

#### Scenario: Import rows
- **WHEN** a user imports 3 valid rows
- **THEN** 3 rows are stored and the answer reports each as `IMPORTED`

#### Scenario: One invalid row
- **WHEN** one row of the request has an amount of `"0"` or a kind that does not fit its direction
- **THEN** the response is 400, it names that row, and nothing is stored

#### Scenario: Another user's account or category
- **WHEN** a row names an account or category of another user
- **THEN** the response is 404 and nothing is stored

#### Scenario: Too many rows
- **WHEN** a request has more than 5000 rows, or two rows with the same import key
- **THEN** the response is 400 and nothing is stored

### Requirement: Importing again adds nothing
The system SHALL skip a row whose import key the user has already stored, and leave the stored row unchanged.

#### Scenario: Same request twice
- **WHEN** the same request is sent again after the user has edited one of its rows
- **THEN** every row is reported as `ALREADY_IMPORTED`, no row is added and the edit stays

#### Scenario: Same key for two users
- **WHEN** two users import rows with the same key
- **THEN** each stores their own row

### Requirement: Rows already received from the bank are skipped
The system SHALL skip an imported row that has the same date, amount and direction as a bank row of the user. One bank row skips at most one imported row. The answer lists the skipped rows and the bank rows in the imported date range that matched nothing.

#### Scenario: Already received
- **WHEN** the request holds a debit that a bank row already records
- **THEN** it is reported as `MATCHED_BANK_ROW` with that row's id and is not stored

#### Scenario: Two equal payments
- **WHEN** the request holds two equal debits on a date and one bank row matches them
- **THEN** one is skipped and one is stored

### Requirement: Dry run
The system SHALL report the outcome of every row without storing anything when a dry run is asked for.

#### Scenario: Dry run
- **WHEN** a user sends rows with `dryRun` true
- **THEN** the answer reports what would happen and no row is stored

### Requirement: Convert the tracker export
The converter SHALL turn each row of the PDF export into one import row with date, amount, direction, account, description and note. It SHALL run on the user's computer and send nothing unless asked to.

#### Scenario: Description over two lines
- **WHEN** a row of the export has a description and a sub-note on the next line
- **THEN** the description and the note of the import row hold them

#### Scenario: Unreadable row
- **WHEN** a dated row has no single amount or no known account
- **THEN** the converter stops, names the page and line, and writes no output

### Requirement: Converted totals match the export
The converter SHALL compare the debits and credits of each account and month with the yearly reports inside the export, and SHALL refuse to write output when any differs.

#### Scenario: Totals match
- **WHEN** every account and month agrees
- **THEN** the output is written and the totals are printed

#### Scenario: Totals differ
- **WHEN** one month of one account differs
- **THEN** the converter names it with both figures and writes no output

### Requirement: Kind of a converted row
The converter SHALL set the kind by the first rule that applies: a move between own accounts is `TRANSFER`; cashback is `INCOME`; category `Investment` is `INVESTMENT`; a credit of category `Return` or `Due` is `REFUND`; any other credit is `INCOME`; any other debit is `EXPENSE`.

#### Scenario: Cashback filed under Return
- **WHEN** a credit described as cashback has category `Return`
- **THEN** its kind is `INCOME`

#### Scenario: Money returned
- **WHEN** a credit that is not cashback has category `Return`
- **THEN** its kind is `REFUND`

#### Scenario: Cash conversion
- **WHEN** a row is described as `Converted To Cash`
- **THEN** its kind is `TRANSFER`, whatever its category says

### Requirement: Category of a converted row
The converter SHALL map the tracker's category names to the user's existing categories of a matching kind, and SHALL stop when a name has no mapping. Rows without a category, and `TRANSFER` and `INVESTMENT` rows, get none.

#### Scenario: Different spelling
- **WHEN** an expense has category `Food and Dining`
- **THEN** it gets the category `Food & Dining`

#### Scenario: Unmapped name
- **WHEN** the export holds a category name the mapping does not know
- **THEN** the converter lists it and writes no output
