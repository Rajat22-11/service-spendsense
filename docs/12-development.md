# Development

## Requirements

Java 21 and Docker. Maven comes with the wrapper (`mvnw`).

## Run locally

1. Copy `.env.example` to `.env`. Set `DB_PASSWORD` and `APP_OWNER_PASSWORD_HASH`
   ([how to make the hash](09-authentication-security.md#the-first-admin)). `.env.example` has
   `SPRING_PROFILES_ACTIVE=aiven`; remove it for a local plain broker or for `-NoKafka`.
2. Start the database and the service:

```powershell
docker compose --env-file .env -f infrastructure/docker/postgres/docker-compose.yml up -d
.\scripts\live.ps1 -NoKafka     # API only
.\scripts\live.ps1              # also consumes events
```

3. Check:

```powershell
curl.exe http://localhost:8080/actuator/health
curl.exe -u owner@example.com http://localhost:8080/api/me
```

The application does not read `.env` itself; `scripts/live.ps1` loads it into the process, and for the `aiven` profile
checks that the certificate is a CA certificate.

## Feed it a test event

With a local broker on `localhost:9092` and the service started without the `aiven` profile, send one line of JSON to
`spendsense.transactions`:

```json
{"schemaVersion":1,"eventType":"TRANSACTION","dedupeKey":"MSG|primary|<dev-1@test>","source":{"mailboxId":"primary"},"account":{"bank":"HDFC","instrument":"BANK_ACCOUNT","last4":"5678"},"transaction":{"direction":"DEBIT","nature":"SPEND","channel":"UPI","amount":"40.00","transactionDate":"2026-12-24"},"counterparty":{"name":"SAMPLE STORE"}}
```

```bash
kafka-console-producer.sh --bootstrap-server localhost:9092 --topic spendsense.transactions
```

## Import the tracker export

`scripts/history/` turns the PDF export of the previous expense tracker into rows for
[`POST /api/transactions/import`](api/transactions.md). It needs Python 3.9 or later and `pdftotext` with `-table`
(the Xpdf one that comes with Git for Windows). It runs on your computer and sends nothing without `--send`.

1. Copy `mapping.example.json` to a folder **outside** the repository. Put in your account ids
   (`GET /api/accounts`, create missing ones with `POST /api/accounts`), the phrases that mark a move between your own
   accounts, and the ledger category for each category of the tracker. Create extra categories with
   `POST /api/categories`.
2. Convert, and check the printed `TRANSFER` rows and a sample of `rows.json`:

   ```powershell
   python scripts\history\convert.py export.pdf --mapping mapping.json --out rows.json
   ```

   It writes nothing unless every account and month matches the yearly reports inside the export.
3. Set opening balances and dates with `PATCH /api/accounts/{id}`. The export does not show them as rows.
4. Dry run, then store. The password is asked for.

   ```powershell
   python scripts\history\convert.py export.pdf --mapping mapping.json --out rows.json --send https://<service> --email <you>
   python scripts\history\convert.py export.pdf --mapping mapping.json --out rows.json --send https://<service> --email <you> --apply
   ```

5. Compare each account `balance` with the export.

Rows are inserted one at a time. Against a distant database count about half a second a row, half an hour for 3600
rows. Keep the service running until it finishes; nothing is visible before the end.

The export, the mapping and the output hold private data: keep them out of Git.

Kind of a row, first rule that applies: a transfer phrase gives `TRANSFER`; a cashback credit `INCOME`; category
`Investment` `INVESTMENT`; a credit of category `Return` or `Due` `REFUND`; any other credit `INCOME`; else `EXPENSE`.

## Tests

```powershell
.\mvnw.cmd verify
```

Tests start their own Postgres (Testcontainers) and an embedded Kafka. Surefire runs two forks, each with its own
database. All data is fake.

| Test | Proves |
|---|---|
| `LedgerApplicationTest` | the context starts and entities match the schema |
| `ingest/EventImporterTest` | each nature, statements, missing `last4`, duplicates keep edits, invalid events |
| `ingest/KafkaIngestTest` | end to end; a bad record does not block; nothing lost when the database fails |
| `transaction/TransactionApiTest` | filters, read-only bank fields, stale version |
| `friend/FriendBalanceTest` | split limits, settlements, negative balance, over-linking |
| `transaction/ImportTest` | repeat runs, bank-row matching, dry run |
| `scripts/history/test_convert.py` | export reading, totals, kind rules. Run `python -m unittest discover scripts/history`; CI does not |
| `summary/SummaryTest` | refunds, transfers, ignored rows, settlements not counted as income |
| `config/SecurityTest` | 401, 403, open health, CORS, sign-up off |
| `config/RequestLogTest` | request ids and log lines |
| `common/ApiErrorTest` | error format, codes, field names |
| `common/OutageTest` | 503 while the database is unavailable |
| `IsolationTest` | users cannot reach each other's data |
| `user/UserTest`, `user/SignUpTest` | hashing, duplicates, first admin, delete, sign-up |

Integration tests extend `IntegrationTest`, which empties the database before each test and offers helpers for users and
requests.

## Conventions

- Package by feature. Records for requests, responses and events. Constructor injection.
- Thin controllers; rules and `@Transactional` in services.
- Never `findById` on owned data in a service; use `findByIdAndUserId`.
- A user id is never read from the request outside `/api/admin/**`.
- Errors are `ApiException` with an `ErrorCode`.
- Log ids, codes and types only.
- No interface with one implementation, no mapper library; ask before adding a dependency.

## Common changes

**A new endpoint.** Add it to the feature's controller, scope every query by user id, add a case to `IsolationTest`, and
document it under `docs/api/`.

**A new error.** Add a value to `ErrorCode` (the name is part of the API), throw `ApiException`, and add it to the table in
[the API reference](api/README.md#all-codes).

**A schema change.** Add `V2__name.sql` and update the entity.

**A new bank or mail format.** Add a fetcher filter, a parser class with a fixture and an expected file, and nothing in the
ledger unless a new nature or channel appears. Note that the parser's `EventFactory` currently fixes the bank name to
`HDFC`, so a second bank also needs a change there.

**A new event field.** Add it to the parser's `ParsedEvent`, then to `LedgerEvent` if the ledger needs it.

## Change process

The repository uses OpenSpec: proposals, designs, specs and tasks are under `openspec/changes/`.
