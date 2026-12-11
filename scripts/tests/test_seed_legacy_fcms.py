import importlib.util
import io
import json
import unittest
from pathlib import Path


spec = importlib.util.spec_from_file_location(
    "seed_legacy_fcms", Path(__file__).resolve().parents[1] / "seed-legacy-fcms.py"
)
seed = importlib.util.module_from_spec(spec)
spec.loader.exec_module(seed)


class LegacySeedTests(unittest.TestCase):
    def test_literals_are_parsed_and_directives_are_discarded(self):
        export = (
            "/*!40101 SET NAMES utf8mb4 */; SET time_zone = \"+00:00\";\n"
            "INSERT INTO \x60users\x60 (\x60id\x60,\x60password\x60,\x60fname\x60,\x60otp\x60) "
            "VALUES (3,'secret','Juma\\'s (office);',1234);"
        )
        self.assertEqual(seed.read_export(export.encode()), {
            "users": [{"id": "3", "fname": "Juma's (office);"}]
        })

    def test_rejects_non_literal_payloads_and_unknown_tables(self):
        for payload in (
            "INSERT INTO \x60users\x60 (\x60id\x60) VALUES (now());",
            "INSERT INTO \x60anything\x60 (\x60id\x60) VALUES (22);",
            "DROP DATABASE fcms;",
        ):
            with self.subTest(payload=payload), self.assertRaises(seed.ImportError):
                seed.read_export(payload.encode())

    def test_normalizes_unknown_dates_and_preserves_source_evidence(self):
        row = {"id": "7", "entry_date": "0000-00-00", "saccos_name": "", "status": "ACTIVE",
               "annual_fee": "not recorded", "pfile": "old-contract.pdf"}
        target, records, rejected = seed.build_seed({"saccos": [row]}, "b"*64)
        self.assertEqual(rejected, [])
        profile = target["saccos"][0]
        self.assertEqual(profile["saccos_name"], "SAC-7")
        self.assertIsNone(profile["entry_date"])
        self.assertTrue(profile["legacy_joining_date_unknown"])
        self.assertNotIn("contract_file", profile)
        self.assertNotIn("annual_fee", profile)
        self.assertEqual(records[0]["evidence"]["annual_fee"], "not recorded")

    def test_removed_finance_sources_leave_no_history_or_evidence_payload(self):
        sources = ("expenses", "income", "petty_cash", "cloud_backup")
        tables = {name: [{"id": "1", "amount": "55.75", "description": "private"}] for name in sources}
        target, records, rejected = seed.build_seed(tables, "a"*64)
        self.assertFalse(rejected)
        self.assertFalse(target)
        self.assertEqual({r["source_table"] for r in records}, set(sources))
        for record in records:
            self.assertEqual(record["disposition"], "excluded")
            self.assertNotIn("evidence", record)

    def test_sms_remains_historical_with_exact_amounts(self):
        tables = {"bulk_sms": [{"id": "5", "trans_date": "2026-11-01",
            "amount_in": "12.34", "amount_out": "0.01", "sms_units_in": "15",
            "sms_units_out": "3", "sms_balance_before": "10", "sms_balance_after":"22"}]}
        target, records, rejected = seed.build_seed(tables, "e"*64)
        self.assertFalse(rejected)
        self.assertEqual(set(target), {"legacy_finance_history"})
        self.assertEqual(records[0]["disposition"], "history")
        history = target["legacy_finance_history"][0]
        self.assertEqual((history["amount_in"], history["amount_out"]), ("12.34", "0.01"))
        self.assertEqual((history["stock_before"], history["stock_after"]), (10, 22))

    def test_json_copy_never_places_source_data_on_a_psql_command_line(self):
        stream = io.StringIO()
        seed.csv_copy(stream, [{"description": "first\n\\.\nlast"}])
        lines = stream.getvalue().splitlines()
        self.assertEqual(len(lines), 2)
        self.assertEqual(lines[1], "\\.")
        self.assertEqual(json.loads(next(seed.csv.reader(lines))[0])["description"], "first\n\\.\nlast")


if __name__ == "__main__":
    unittest.main()
