"""Reads the text that `pdftotext -table` makes of the tracker's PDF export.

A dated line is one row: date, description, category, account and one amount. Descriptions and categories wrap onto
the lines below. Column positions differ from page to page, so they are taken from each page itself. The yearly
reports inside the export give the totals that the rows have to add up to.
"""
import calendar
import re
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from datetime import date
from decimal import Decimal

MONEY = r"-?₹?-?\d{1,3}(?:,\d{2,3})*\.\d\d"
DATED = re.compile(r"^\s*(\d\d)-(\d\d)-(\d{4})(?=\s|$)")
ROW_END = re.compile(r"\s(?P<account>\S+)\s+(?P<amount>" + MONEY + r")\s*$")
SEGMENT = re.compile(r"\S+(?: \S+)*")
MONTHS = {name: number for number, name in enumerate(calendar.month_abbr) if name}
MONTH_TITLE = re.compile(r"^(?:" + "|".join(calendar.month_name[1:]) + r") \d{4}$")
REPORT_TITLE = re.compile(r"^Yearly Report (\d{4}) ?- ?(\S+)$")


class ExportError(Exception):
    """The export cannot be read with certainty."""


@dataclass
class Row:
    page: int
    line: int
    date: date
    account: str
    direction: str
    amount: Decimal
    description: str = ""
    notes: list = field(default_factory=list)
    category: str = ""

    @property
    def note(self):
        return " ".join(self.notes)


def decode(raw):
    """pdftotext writes characters such as emoji as two surrogates, which plain UTF-8 refuses."""
    text = raw.decode("utf-8", "surrogatepass")
    return text.encode("utf-16", "surrogatepass").decode("utf-16", "replace")


def plain(name):
    """A category name without emoji and without repeated spaces."""
    return " ".join(re.sub(r"[^\x20-\x7e]", " ", name).split())


def money(text):
    return Decimal(text.replace("₹", "").replace(",", ""))


def squash(line):
    return " ".join(line.split())


def segments(text, offset=0):
    """Runs of words that are one space apart, with the column each starts at."""
    return [(found.start() + offset, found.group()) for found in SEGMENT.finditer(text)]


def category_column(lines, names):
    """Where the category column starts on a page: where known names, or their first words, most often do."""
    starts = Counter()
    for line in lines:
        dated, end = DATED.match(line), ROW_END.search(line)
        if not dated or not end:
            continue
        found = segments(line[dated.end():end.start()], dated.end())
        if found and any(name == plain(found[-1][1]) or name.startswith(plain(found[-1][1]) + " ")
                         for name in names):
            starts[found[-1][0]] += 1
    return starts.most_common(1)[0][0] if starts else None


def amount_columns(lines):
    """Where income and expense amounts end on a page, from the lines that total both."""
    pattern = re.compile(r"^\s*(" + MONEY + r")\s+(" + MONEY + r")\s*$")
    ends = [(found.end(1), found.end(2)) for found in map(pattern.match, lines) if found]
    return Counter(ends).most_common(1)[0][0] if ends else None


def read(text, accounts, categories):
    """Returns the rows and the reported totals as {(year, month, account): (income, expense)}."""
    names = {plain(name) for name in categories}
    rows, reported = [], {}
    report = row = None
    column = columns = None
    for page, content in enumerate(text.split("\f"), 1):
        lines = content.split("\n")
        column = category_column(lines, names) or column
        columns = amount_columns(lines) or columns
        for number, line in enumerate(lines, 1):
            flat = squash(line)
            if not flat:
                continue
            title = REPORT_TITLE.match(flat)
            if title:
                report, row = (int(title.group(1)), title.group(2)), None
            elif MONTH_TITLE.match(flat):
                report = row = None
            elif report:
                month = MONTHS.get(flat.split()[0])
                amounts = re.findall(MONEY, flat)
                if month and len(amounts) >= 2:
                    reported[report[0], month, report[1]] = (money(amounts[0]), money(amounts[1]))
            elif DATED.match(line):
                row = dated_row(line, page, number, accounts, column, columns)
                rows.append(row)
            elif (flat.startswith(("C/F", "Date ", "Balance", "Day to Day"))
                  or re.fullmatch(r"(?:" + MONEY + r" ?)+", flat)):
                row = None
            elif row:
                add_wrapped(row, line, column, names)
    return rows, reported


def dated_row(line, page, number, accounts, column, columns):
    where = f"page {page}, line {number}"
    dated, end = DATED.match(line), ROW_END.search(line)
    if not end or end.group("account") not in accounts:
        raise ExportError(f"{where}: no single amount after a known account: {squash(line)}")
    if columns is None or column is None:
        raise ExportError(f"{where}: the columns of this page cannot be told apart")
    day, month, year = map(int, dated.groups())
    income, expense = columns
    credit = abs(end.end("amount") - income) < abs(end.end("amount") - expense)
    row = Row(page, number, date(year, month, day), end.group("account"), "CREDIT" if credit else "DEBIT",
              money(end.group("amount")))
    words = []
    for start, part in segments(line[dated.end():end.start()], dated.end()):
        if abs(start - column) <= 3:
            row.category = plain(part)
        else:
            words.append(part)
    row.description = squash(" ".join(words))
    return row


def continued(category, part, names):
    """The category with its wrapped part, which starts a new word or finishes a broken one. None if neither."""
    for longer in (f"{category} {part}", category + part):
        if any(name == longer or name.startswith(longer + " ") for name in names):
            return longer
    return None


def add_wrapped(row, line, column, names):
    words = []
    end = None
    for start, part in segments(line):
        in_column = column is not None and abs(start - column) <= 3 and row.category
        longer = continued(row.category, plain(part), names) if in_column else None
        if longer:
            row.category = longer
        elif in_column and (end is None or start - end >= 8):
            # Far from any other text, so it belongs to a category the mapping does not know.
            row.category = squash(row.category + " " + plain(part))
        else:
            words.append(part)
        end = start + len(part)
    if words:
        note = squash(" ".join(words))
        if row.description:
            row.notes.append(note)
        else:
            row.description = note


def differences(rows, reported):
    """Every account and month whose rows do not add up to the yearly report, as readable lines."""
    sums = defaultdict(lambda: [Decimal(0), Decimal(0)])
    for row in rows:
        sums[row.date.year, row.date.month, row.account][row.direction == "DEBIT"] += row.amount
    found = []
    for key in sorted(set(sums) | set(reported)):
        ours = tuple(sums.get(key, (Decimal(0), Decimal(0))))
        theirs = reported.get(key)
        year, month, account = key
        label = f"{account} {calendar.month_abbr[month]} {year}: rows give income {ours[0]} expense {ours[1]}"
        if theirs is None:
            found.append(f"{label}, the export has no report for it")
        elif ours != theirs:
            found.append(f"{label}, the report says income {theirs[0]} expense {theirs[1]}")
    return found
