import json
import io
import stat
import tempfile
import unittest
from pathlib import Path
from urllib.parse import parse_qs, urlsplit
from unittest.mock import patch

import validate


class FakeClient:
    def __init__(self):
        self.urls = []

    def authenticate(self, client_id, client_secret):
        assert client_id == "fake-client"
        assert client_secret == "fake-secret"
        return "fake-api-key"

    def request_json(self, method, path_or_url, api_key=None, body=None):
        self.urls.append((method, path_or_url, api_key, body))
        parsed = urlsplit(path_or_url)
        query = parse_qs(parsed.query)
        if parsed.path == "/accounts":
            page = int(query["page"][0])
            if page == 1:
                return {"page": 1, "totalPages": 2, "results": [{
                    "id": "account-bank", "type": "BANK", "subtype": "CHECKING_ACCOUNT",
                    "owner": "Pessoa Fictícia", "number": "0000/12345-0",
                }]}
            return {"page": 2, "totalPages": 2, "results": [{
                "id": "account-card", "type": "CREDIT", "subtype": "CREDIT_CARD",
                "owner": "Pessoa Fictícia", "number": "xxxx0000",
            }]}
        if parsed.path == "/v2/transactions":
            account_id = query["accountId"][0]
            if account_id == "account-bank":
                if "after" not in query:
                    return {"results": [{
                        "id": "transaction-bank", "accountId": account_id, "date": "2026-01-03T00:00:00Z",
                        "status": "POSTED", "type": "DEBIT", "amount": -20,
                        "description": "Loja Fictícia",
                    }], "next": "?accountId=account-bank&after=bank-page-2"}
                return {"results": [], "next": None}
            return {"results": [
                {"id": "transaction-installment", "accountId": account_id, "date": "2026-01-04",
                 "status": "PENDING", "type": "DEBIT", "amount": 12.5,
                 "creditCardMetadata": {"installmentNumber": 2, "totalInstallments": 5}},
                {"id": "transaction-credit", "accountId": account_id, "date": "2026-01-05",
                 "status": "POSTED", "type": "CREDIT", "amount": -7.25, "currencyCode": "BRL"},
            ], "next": None}
        if parsed.path == "/bills":
            if int(query["page"][0]) == 1:
                return {"page": 1, "totalPages": 2, "results": [{"id": "bill-fake", "status": "OPEN"}]}
            return {"page": 2, "totalPages": 2, "results": [{"id": "bill-fake-2", "status": "PAID"}]}
        if parsed.path == "/v2/investments":
            if "after" not in query:
                return {"results": [{"id": "investment-fake", "type": "FIXED_INCOME", "status": "ACTIVE"}],
                        "next": "?itemId=item-fake&after=investments-page-2"}
            return {"results": [], "next": None}
        raise AssertionError(f"Unexpected request path: {parsed.path}")


class PluggyValidationTests(unittest.TestCase):
    def test_auth_uses_environment_values_in_post_body(self):
        class Response(io.BytesIO):
            def __enter__(self):
                return self

            def __exit__(self, *args):
                self.close()

        with patch.object(validate.urllib.request, "urlopen", return_value=Response(b'{"apiKey":"fake-api-key"}')) as opener:
            api_key = validate.PluggyClient().authenticate("fake-client", "fake-secret")

        request = opener.call_args.args[0]
        self.assertEqual("POST", request.method)
        self.assertEqual("https://api.pluggy.ai/auth", request.full_url)
        self.assertEqual({"clientId": "fake-client", "clientSecret": "fake-secret"}, json.loads(request.data))
        self.assertEqual("fake-api-key", api_key)

    def test_collects_all_product_pages_writes_one_raw_capture_and_sanitized_summary(self):
        client = FakeClient()
        with tempfile.TemporaryDirectory() as temp_dir:
            run_dir, summary = validate.run(client, "fake-client", "fake-secret", ["item-fake"], Path(temp_dir))

            self.assertEqual(2, summary["accountCount"])
            self.assertEqual(3, summary["transactions"]["count"])
            self.assertEqual({"from": "2026-01-03", "to": "2026-01-05"}, summary["transactions"]["dateRange"])
            self.assertEqual({"PENDING": 1, "POSTED": 2}, summary["transactions"]["statuses"])
            self.assertEqual(1, summary["transactions"]["futureInstallmentRecords"])
            self.assertEqual({"BRL": {"count": 1, "amountAbsolute": "7.25"}},
                             summary["transactions"]["creditCardCreditsByCurrency"])
            self.assertEqual(2, summary["billCount"])
            self.assertEqual(1, summary["investmentCount"])
            self.assertTrue((run_dir / "raw.json").is_file())
            self.assertEqual(0o700, stat.S_IMODE(run_dir.stat().st_mode))
            self.assertEqual(0o600, stat.S_IMODE((run_dir / "raw.json").stat().st_mode))
            self.assertFalse((run_dir / "auth.json").exists())
            raw_text = (run_dir / "raw.json").read_text(encoding="utf-8")
            self.assertIn("Pessoa Fictícia", raw_text)
            self.assertNotIn("fake-api-key", raw_text)
            summary_text = json.dumps(summary, ensure_ascii=False)
            self.assertNotIn("Pessoa Fictícia", summary_text)
            self.assertNotIn("Loja Fictícia", summary_text)
            self.assertNotIn("account-bank", summary_text)
            self.assertTrue(any("/v2/transactions?accountId=account-bank&after=bank-page-2" in row[1] for row in client.urls))
            self.assertTrue(any("/bills?accountId=account-card&page=2&pageSize=500" in row[1] for row in client.urls))
            self.assertTrue(any("/v2/investments?itemId=item-fake&after=investments-page-2" in row[1] for row in client.urls))

    def test_comparison_reports_new_removed_altered_and_possible_pending_posted_id_swap(self):
        previous = fake_snapshot([
            {"id": "stable", "accountId": "acct", "status": "POSTED", "amount": 4},
            {"id": "old-pending", "accountId": "acct", "status": "PENDING", "amount": -15,
             "currencyCode": "BRL", "date": "2026-01-02", "description": "Mercado Fictício"},
            {"id": "changed", "accountId": "acct", "status": "PENDING", "amount": 9},
        ])
        current = fake_snapshot([
            {"id": "stable", "accountId": "acct", "status": "POSTED", "amount": 4},
            {"id": "new-posted", "accountId": "acct", "status": "POSTED", "amount": -15,
             "currencyCode": "BRL", "date": "2026-01-02", "description": "Mercado Fictício"},
            {"id": "changed", "accountId": "acct", "status": "POSTED", "amount": 9},
            {"id": "brand-new", "accountId": "acct", "status": "POSTED", "amount": 3},
        ])

        diff = validate.compare_snapshots(previous, current)

        self.assertEqual([{"accountId": "acct", "id": "brand-new"}, {"accountId": "acct", "id": "new-posted"}], diff["newIds"])
        self.assertEqual([{"accountId": "acct", "id": "old-pending"}], diff["removedIds"])
        self.assertEqual([{"accountId": "acct", "id": "changed", "changedFields": ["status"]}], diff["altered"])
        self.assertEqual([{"accountId": "acct", "oldPendingId": "old-pending", "newPostedId": "new-posted"}],
                         diff["possiblePendingToPostedIdSwaps"])

    def test_environment_requires_credentials_and_item_ids(self):
        with self.assertRaises(ValueError):
            validate.required_environment({})
        self.assertEqual(("id", "secret", ["item-a", "item-b"]), validate.required_environment({
            "PLUGGY_CLIENT_ID": "id", "PLUGGY_CLIENT_SECRET": "secret", "PLUGGY_ITEM_IDS": "item-a, item-b",
        }))

    def test_cursor_rejects_absolute_next_url(self):
        with self.assertRaises(RuntimeError):
            validate._next_url("/v2/transactions", "https://elsewhere.invalid/?after=cursor")


def fake_snapshot(transactions):
    return {"items": [{
        "itemId": "item-fake",
        "accountsPages": [{"results": [{"id": "acct", "subtype": "CHECKING_ACCOUNT"}]}],
        "accountCollections": [{"accountId": "acct", "transactionsPages": [{"results": transactions}]}],
        "investmentPages": [],
    }]}


if __name__ == "__main__":
    unittest.main()
