# Known limits

## Money and splits

| Behaviour | What to do |
|---|---|
| A refund of a split expense does not reduce friends' shares | Edit the split by hand |
| A UPI payment to yourself or to your own card arrives as an expense | Change its kind to `TRANSFER` |
| Setting a split expense to `IGNORED` removes it from the summary, but friends still owe their shares, because balances count every split | Clear the split first with `PUT .../splits` and `[]` |
| A credit with linked repayments can still be set to `IGNORED` or `TRANSFER`; the repayments keep reducing the friend's balance | Undo the settlement first if it was wrong |
| Inactive friends can still be given shares and settlements | Hide them in the UI |
| A category's kind is not checked against the row's kind | Offer only matching categories in the UI |
| The import skips a row only for a bank row of the same date, amount and direction | Check `unmatchedBankTransactionIds` and the skipped rows |
| A bank event that arrives after the same payment was imported is stored again | Set one of the two to `IGNORED`, or delete the imported one |
| The converter reads only the previous tracker's PDF layout | Write another reader for another format |
| A statement or bill payment that arrives before the card is known has no account, and is not linked later | None |

## Pipeline

| Behaviour | Notes |
|---|---|
| Only HDFC mails are parsed | See [development](12-development.md#common-changes) |
| The fetcher's `hdfc-alerts` keywords do not include `successfully added`, so a NEFT "amount added" mail is not published although the parser can read it | Add the keyword to the filter |
| Several formats are tested only against sample text | See [parser rules](03-email-parser.md#rules) |
| Kafka keeps messages about 3 days | A longer outage needs a [mail replay](11-operations.md#replay-mails) |
| `spendsense.parse-failed` has no consumer or alert | Failed mails disappear after retention unless someone looks |
| A service that is asleep consumes nothing | See [when things run](01-system-overview.md#when-things-run) |
| The parser is woken only every 6 hours, as its README describes | Events reach the ledger late |
| The ledger sleeps between `keep-alive` calls | An API request can wait a minute or more for it to start |
| The `keep-alive` workflow can start late, and GitHub disables it after 60 days without repository activity | Events wait longer for the ledger |

## API and service

| Behaviour | Notes |
|---|---|
| With a database that is reachable but not responding, a request can take 60 s or more before it fails. A stopped database gives 503 after about 10 s | The 60 s is the JDBC `socketTimeout`. Seen locally with a paused Postgres container |
| No endpoints to delete accounts or categories, or to list settlements | |
| A category or account cannot be removed from a row, only replaced | |
| No password reset, login rate limiting, tokens or email verification | See [authentication](09-authentication-security.md#not-done-yet) |
| Nothing backs up the database | See [backup](10-infrastructure-deployment.md#backup-and-rollback) |
| A URL the web server cannot parse, such as `/api/%zz`, gets Tomcat's own HTML 400 | |
