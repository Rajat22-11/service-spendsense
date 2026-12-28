# Proposal

## Why

A read-through of the service found the same code written several times and two small parts that add little for the person using or running it. Cleaning this up now is cheap, before the rebuild is committed and deployed.

## What Changes

- Find the root cause of an exception with one existing Spring helper instead of three hand-written loops.
- Build every page request through one shared helper instead of in six places.
- Add up money amounts through one shared helper instead of repeating it in the transaction and friend code.
- Remove the startup line that says which parts are turned on (`ledger ready ...`).
- Remove the custom answer for a refused browser origin. The request is still refused with 403, but the body is plain text instead of a problem with a code. A browser script on a refused origin could never read that body.

Not included: moving splits and settlements into the `transaction` package, and removing `.claude/` from the repository.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `api-support`: a refused browser origin is no longer answered in the problem format, and the log no longer says at start which parts are turned on.

`api-support` is defined by the change `ledger-rebuild`, which is not archived yet. `ledger-rebuild` has to be archived before this change.

## Impact

- Code: `common`, `config`, `ingest`, `account`, `category`, `statement`, `transaction`, `friend` and `user` packages.
- API: only the body of the 403 for a refused origin.
- Logs: one line fewer at start. The request line for a refused origin still carries `FORBIDDEN`.
- No database, configuration or dependency change.
