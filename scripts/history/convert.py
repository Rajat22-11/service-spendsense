"""Turns the tracker's PDF export into rows for POST /api/transactions/import.

    python convert.py export.pdf --mapping mapping.json --out rows.json
    python convert.py export.pdf --mapping mapping.json --out rows.json --send http://localhost:8080 --email you@x.y

The first form only writes a file. With --send the rows go to the ledger as a dry run; --apply stores them.
Keep the export, the mapping and the output outside the repository: they hold private data.
"""
import argparse
import base64
import getpass
import hashlib
import json
import re
import subprocess
import sys
import urllib.error
import urllib.request
from collections import Counter
from pathlib import Path

import export

REPOSITORY = Path(__file__).resolve().parents[2]


def kind_of(row, transfers):
    """The first rule that applies."""
    text = f"{row.description} {row.note}".lower()
    if any(re.search(r"\b" + re.escape(phrase.lower()) + r"\b", text) for phrase in transfers):
        return "TRANSFER"
    if row.direction == "CREDIT" and "cashback" in text.replace("cash back", "cashback"):
        return "INCOME"
    if row.category == "Investment":
        return "INVESTMENT"
    if row.direction == "CREDIT":
        return "REFUND" if row.category in ("Return", "Due") else "INCOME"
    return "EXPENSE"


def to_import_rows(rows, mapping):
    """Rows with account and category names; the ids are looked up when they are sent."""
    categories = {export.plain(name): target for name, target in mapping["categories"].items()}
    unmapped = sorted({row.category for row in rows if row.category and row.category not in categories})
    if unmapped:
        raise export.ExportError("categories without a mapping: " + ", ".join(unmapped))
    seen = Counter()
    result = []
    for row in rows:
        kind = kind_of(row, mapping["transferPhrases"])
        identity = (row.date.isoformat(), row.account, row.direction, str(row.amount), row.description, row.note)
        seen[identity] += 1
        key = hashlib.sha256("\x1f".join((*identity, str(seen[identity]))).encode()).hexdigest()[:32]
        category = None
        if row.category and kind not in ("TRANSFER", "INVESTMENT"):
            # A refund and an expense take an expense category.
            side = "INCOME" if kind == "INCOME" else "EXPENSE"
            category = categories[row.category].get(side)
        result.append({"importKey": key, "kind": kind, "direction": row.direction, "amount": str(row.amount),
                       "txnDate": row.date.isoformat(), "account": row.account, "category": category,
                       "counterpartyName": row.description or None, "note": row.note or None})
    return result


def convert(text, mapping):
    rows, reported = export.read(text, set(mapping["accounts"]), mapping["categories"])
    if not rows:
        raise export.ExportError("no rows found")
    wrong = export.differences(rows, reported)
    if wrong:
        raise export.ExportError("the totals differ from the yearly reports:\n  " + "\n  ".join(wrong))
    return to_import_rows(rows, mapping)


def resolve(rows, account_ids, categories):
    """Replaces the names with the ids of the ledger. A category is found by name and kind."""
    ids = {(category["name"], category["kind"]): category["id"] for category in categories}

    def side(row):
        return "INCOME" if row["kind"] == "INCOME" else "EXPENSE"

    missing = sorted({f"{row['category']} ({side(row)})" for row in rows
                      if row["category"] and (row["category"], side(row)) not in ids})
    if missing:
        raise export.ExportError("create these categories with POST /api/categories first: " + ", ".join(missing))
    sent = []
    for row in rows:
        body = {name: value for name, value in row.items() if name not in ("account", "category")}
        body["accountId"] = account_ids[row["account"]]
        body["categoryId"] = ids[row["category"], side(row)] if row["category"] else None
        sent.append(body)
    return sent


class Ledger:
    def __init__(self, url, email, password):
        if not url.startswith("https://") and not re.match(r"http://(localhost|127\.0\.0\.1)[:/]?", url):
            raise export.ExportError("use https, so that the password is not sent in the clear")
        self.url = url.rstrip("/")
        self.login = "Basic " + base64.b64encode(f"{email}:{password}".encode()).decode()

    def call(self, path, body=None):
        request = urllib.request.Request(self.url + path, None if body is None else json.dumps(body).encode(),
                                         {"Authorization": self.login, "Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(request, timeout=3600) as response:
                return json.load(response)
        except urllib.error.HTTPError as error:
            raise export.ExportError(f"{path}: {error.code} {error.read().decode(errors='replace')}")
        except OSError as error:
            raise export.ExportError(f"{path}: {error}. Running the import again is safe.")

    def categories(self):
        found, page = [], 0
        while True:
            answer = self.call(f"/api/categories?size=100&page={page}")
            found += answer["content"]
            page += 1
            if page >= answer["page"]["totalPages"]:
                return found


def extract(path):
    if path.suffix.lower() != ".pdf":
        return export.decode(path.read_bytes())
    done = subprocess.run(["pdftotext", "-table", "-enc", "UTF-8", str(path), "-"], capture_output=True, check=True)
    return export.decode(done.stdout)


def summarise(rows):
    print(f"{len(rows)} rows, every account and month matches the yearly reports")
    for kind, count in sorted(Counter(row["kind"] for row in rows).items()):
        print(f"  {kind}: {count}")
    print("TRANSFER rows, check that each is a move between your own accounts:")
    for row in rows:
        if row["kind"] == "TRANSFER":
            print(f"  {row['txnDate']} {row['account']} {row['direction']} {row['amount']} "
                  f"{row['counterpartyName'] or ''} {row['note'] or ''}".rstrip())


def main(arguments=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("export", type=Path, help="the PDF, or its pdftotext -table output")
    parser.add_argument("--mapping", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--send", metavar="URL")
    parser.add_argument("--email")
    parser.add_argument("--apply", action="store_true", help="store the rows; without it the send is a dry run")
    options = parser.parse_args(arguments)
    sys.stdout.reconfigure(errors="replace")
    try:
        if options.out.resolve().is_relative_to(REPOSITORY):
            raise export.ExportError("write the output outside the repository")
        mapping = json.loads(options.mapping.read_text(encoding="utf-8"))
        rows = convert(extract(options.export), mapping)
        options.out.write_text(json.dumps(rows, indent=1, ensure_ascii=False), encoding="utf-8")
        summarise(rows)
        if options.send:
            if not options.email:
                raise export.ExportError("--send needs --email")
            ledger = Ledger(options.send, options.email, getpass.getpass("Ledger password: "))
            body = {"dryRun": not options.apply,
                    "rows": resolve(rows, mapping["accounts"], ledger.categories())}
            answer = ledger.call("/api/transactions/import", body)
            print("imported" if options.apply else "dry run, nothing stored; would import",
                  answer["imported"], "- already imported", answer["alreadyImported"],
                  "- matched bank rows", answer["matchedBankRow"],
                  "- bank rows matching nothing", answer["unmatchedBankTransactionIds"])
            for sent, outcome in zip(body["rows"], answer["rows"]):
                if outcome["outcome"] == "MATCHED_BANK_ROW":
                    print(f"  skipped {sent['txnDate']} {sent['direction']} {sent['amount']} "
                          f"{sent['counterpartyName'] or ''}: bank row {outcome['transactionId']}")
    except (export.ExportError, subprocess.CalledProcessError) as error:
        sys.exit(f"Stopped: {error}")


if __name__ == "__main__":
    main()
