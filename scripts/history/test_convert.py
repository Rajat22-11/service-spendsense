import json
import unittest
from decimal import Decimal
from pathlib import Path

import convert
import export

MAPPING = json.loads(Path(__file__).with_name("mapping.example.json").read_text(encoding="utf-8"))


def line(date="", description="", category="", account="", income="", expense=""):
    """One line laid out in the columns of the export."""
    text = f"{date:<12}{description:<30}{category:<14}{account:<6}"
    return (text + f"{income:>12}" + f"{expense:>20}").rstrip()


def total(income, expense):
    return line(income=income, expense=expense)


def page(*lines):
    header = f"{'Date':<12}{'Description':<30}{'Category':<14}{'Account':<6}Income (Credit)  Expense (Debit)"
    return "\n".join([" " * 30 + "April 2024", header, *lines])


def report(account, income, expense):
    return "\n".join(["        Yearly Report 2024- " + account, "  Month   Income   Expense   Balance",
                      f"  Apr        {income}        {expense}        -1.00"])


TEXT = "\f".join([
    page(line("01-04-2024", "Flat  Rent", "Bills And", "HDFC", expense="2,500.00"),
         line(category="Utilities"),
         line("01-04-2024", "Food", "Food and", "HDFC", expense="35.00"),
         line(description="Extra sauce", category="Dining"),
         line("01-04-2024", "Pocket Money", account="HDFC", income="10,000.00"),
         total("10,000.00", "2,535.00")),
    page(line("02-04-2024", "Tea", "Food and", "CASH", expense="20.00"),
         line(category="Dining"),
         total("0.00", "20.00")),
    report("HDFC", "10,000.00", "2,535.00") + "\n" + report("CASH", "0.00", "20.00"),
])


class ReadTest(unittest.TestCase):

    def test_reads_wrapped_text_both_columns_and_pages(self):
        rows, reported = export.read(TEXT, {"HDFC", "CASH"}, MAPPING["categories"])
        self.assertEqual([(r.description, r.note, r.category, r.account, r.direction, r.amount) for r in rows], [
            ("Flat Rent", "", "Bills And Utilities", "HDFC", "DEBIT", Decimal("2500.00")),
            ("Food", "Extra sauce", "Food and Dining", "HDFC", "DEBIT", Decimal("35.00")),
            ("Pocket Money", "", "", "HDFC", "CREDIT", Decimal("10000.00")),
            ("Tea", "", "Food and Dining", "CASH", "DEBIT", Decimal("20.00"))])
        self.assertEqual(reported[2024, 4, "HDFC"], (Decimal("10000.00"), Decimal("2535.00")))

    def test_broken_category_word_and_a_note_word_in_the_category_column(self):
        text = "\f".join([page(
            line("01-04-2024", "Cinema", "Entertainme", "HDFC", expense="10.00"),
            line(category="nt"),
            line("01-04-2024", "Gym", "Health", "HDFC", expense="5.00"),
            f"{'':<19}{'one  part  of  plan':<23}d",
            total("0.00", "15.00"))])
        rows, _ = export.read(text, {"HDFC"}, MAPPING["categories"])
        self.assertEqual([(r.category, r.note) for r in rows],
                         [("Entertainment", ""), ("Health", "one part of plan d")])

    def test_stops_on_an_unknown_account(self):
        with self.assertRaisesRegex(export.ExportError, "page 1, line 3"):
            export.read(TEXT.replace("HDFC", "ICIC", 1), {"HDFC", "CASH"}, MAPPING["categories"])

    def test_stops_on_a_row_without_an_amount(self):
        with self.assertRaisesRegex(export.ExportError, "no single amount"):
            export.read(TEXT.replace("2,500.00", "", 1), {"HDFC", "CASH"}, MAPPING["categories"])

    def test_decodes_surrogates(self):
        self.assertEqual(export.decode(b"Money \xed\xa0\xbd\xed\xb2\xb5"), "Money \U0001F4B5")


class TotalsTest(unittest.TestCase):

    def test_matching_totals(self):
        self.assertEqual(len(convert.convert(TEXT, MAPPING)), 4)

    def test_one_month_differs(self):
        with self.assertRaisesRegex(export.ExportError, "CASH Apr 2024"):
            convert.convert(TEXT.replace(report("CASH", "0.00", "20.00"), report("CASH", "0.00", "21.00")), MAPPING)


def row(description="Shop", direction="DEBIT", category="", note=None, amount="5.00"):
    return export.Row(1, 1, export.date(2024, 4, 1), "HDFC", direction, Decimal(amount), description,
                      [note] if note else [], category)


class RulesTest(unittest.TestCase):

    def test_kind_rules_in_order(self):
        cases = [
            (row("Converted To Cash", category="Bills And Utilities"), "TRANSFER"),
            (row("Transfer", "CREDIT"), "TRANSFER"),
            (row("Cashback", "CREDIT", "Return"), "INCOME"),
            (row("Groww", category="Investment"), "INVESTMENT"),
            (row("Groww", "CREDIT", "Investment"), "INVESTMENT"),
            (row("Shoes", "CREDIT", "Return"), "REFUND"),
            (row("Ravi", "CREDIT", "Due"), "REFUND"),
            (row("Salary", "CREDIT"), "INCOME"),
            (row("Lunch", category="Return"), "EXPENSE")]
        for given, expected in cases:
            self.assertEqual(convert.kind_of(given, MAPPING["transferPhrases"]), expected, given.description)

    def test_categories(self):
        rows = convert.to_import_rows([row(category="Food and Dining"), row(category="Investment"),
                                       row("Gift", "CREDIT", "Gifts And Donations")], MAPPING)
        self.assertEqual([r["category"] for r in rows], ["Food & Dining", None, "Gifts Received"])

    def test_unmapped_category(self):
        with self.assertRaisesRegex(export.ExportError, "Pets"):
            convert.to_import_rows([row(category="Pets")], MAPPING)

    def test_keys_are_stable_and_equal_rows_differ(self):
        rows = [row(), row(), row(amount="6.00")]
        keys = [r["importKey"] for r in convert.to_import_rows(rows, MAPPING)]
        self.assertEqual(len(set(keys)), 3)
        self.assertEqual(keys, [r["importKey"] for r in convert.to_import_rows(rows, MAPPING)])

    def test_names_become_ids(self):
        rows = convert.to_import_rows([row(category="Food and Dining")], MAPPING)
        categories = [{"id": 7, "name": "Food & Dining", "kind": "EXPENSE"}]
        sent = convert.resolve(rows, {"HDFC": 3}, categories)[0]
        self.assertEqual((sent["accountId"], sent["categoryId"]), (3, 7))
        self.assertNotIn("category", sent)
        with self.assertRaisesRegex(export.ExportError, "Food & Dining"):
            convert.resolve(rows, {"HDFC": 3}, [])

    def test_refuses_plain_http_to_another_host(self):
        with self.assertRaises(export.ExportError):
            convert.Ledger("http://example.test", "a@b.c", "x")


if __name__ == "__main__":
    unittest.main()
