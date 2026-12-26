#!/usr/bin/env python3
"""Read-only Pluggy M1 snapshot collector. Uses only Python's standard library."""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
import uuid
from collections import Counter, defaultdict
from datetime import datetime, timezone
from decimal import Decimal, InvalidOperation
from pathlib import Path
from typing import Any


ROOT = Path(__file__).resolve().parents[2]
API_BASE = "https://api.pluggy.ai"
PAGE_SIZE = 500
RUNS_DIR = ROOT / ".local" / "pluggy-runs"


class PluggyClient:
    def __init__(self, base_url: str = API_BASE, timeout: int = 30):
        self.base_url = base_url.rstrip("/")
        self.timeout = timeout

    def request_json(self, method: str, path_or_url: str, api_key: str | None = None,
                     body: dict[str, Any] | None = None) -> dict[str, Any]:
        url = path_or_url if path_or_url.startswith("https://") else self.base_url + path_or_url
        headers = {"Accept": "application/json"}
        data = None
        if body is not None:
            headers["Content-Type"] = "application/json"
            data = json.dumps(body).encode("utf-8")
        if api_key:
            headers["X-API-KEY"] = api_key
        request = urllib.request.Request(url, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(request, timeout=self.timeout) as response:
                payload = json.loads(response.read().decode("utf-8"))
        except urllib.error.HTTPError as exc:
            # Do not print response bodies; they may contain financial data.
            path = urllib.parse.urlsplit(url).path
            raise RuntimeError(f"Pluggy returned HTTP {exc.code} for {path}") from None
        except (urllib.error.URLError, TimeoutError, OSError, UnicodeDecodeError, json.JSONDecodeError) as exc:
            path = urllib.parse.urlsplit(url).path
            raise RuntimeError(f"Pluggy request failed for {path}: {type(exc).__name__}") from None
        if not isinstance(payload, dict):
            raise RuntimeError("Pluggy returned a non-object JSON response")
        return payload

    def authenticate(self, client_id: str, client_secret: str) -> str:
        response = self.request_json("POST", "/auth", body={
            "clientId": client_id,
            "clientSecret": client_secret,
        })
        key = response.get("apiKey")
        if not isinstance(key, str) or not key:
            raise RuntimeError("Pluggy authentication response did not contain apiKey")
        return key


def required_environment(environ: dict[str, str] | os._Environ[str] = os.environ) -> tuple[str, str, list[str]]:
    client_id = environ.get("PLUGGY_CLIENT_ID", "").strip()
    client_secret = environ.get("PLUGGY_CLIENT_SECRET", "")
    item_ids = [value.strip() for value in environ.get("PLUGGY_ITEM_IDS", "").split(",") if value.strip()]
    if not client_id or not client_secret or not item_ids:
        raise ValueError("Set PLUGGY_CLIENT_ID, PLUGGY_CLIENT_SECRET, and PLUGGY_ITEM_IDS in the environment")
    if len(item_ids) != len(set(item_ids)):
        raise ValueError("PLUGGY_ITEM_IDS contains duplicate values")
    return client_id, client_secret, item_ids


def _initial_url(path: str, params: dict[str, str | int]) -> str:
    return f"{path}?{urllib.parse.urlencode(params)}"


def _next_url(path: str, next_value: Any) -> str:
    if not isinstance(next_value, str) or not next_value.startswith("?"):
        raise RuntimeError("Pluggy returned an invalid cursor next value")
    parsed = urllib.parse.urlsplit(next_value)
    if parsed.scheme or parsed.netloc or parsed.path or parsed.fragment:
        raise RuntimeError("Pluggy returned a cursor outside the expected endpoint")
    return path + next_value


def _results(payload: dict[str, Any]) -> list[dict[str, Any]]:
    result = payload.get("results")
    if not isinstance(result, list) or any(not isinstance(item, dict) for item in result):
        raise RuntimeError("Pluggy list response did not contain a results array")
    return result


def fetch_cursor_pages(client: PluggyClient, api_key: str, path: str,
                       params: dict[str, str], capture: list[dict[str, Any]]) -> None:
    url = _initial_url(path, params)
    visited: set[str] = set()
    while True:
        if url in visited:
            raise RuntimeError("Pluggy cursor pagination repeated a page")
        visited.add(url)
        page = client.request_json("GET", url, api_key=api_key)
        _results(page)
        capture.append(page)
        next_value = page.get("next")
        if next_value is None:
            return
        url = _next_url(path, next_value)


def fetch_numbered_pages(client: PluggyClient, api_key: str, path: str,
                         params: dict[str, str], capture: list[dict[str, Any]]) -> None:
    page_number = 1
    total_pages: int | None = None
    while total_pages is None or page_number <= total_pages:
        page = client.request_json("GET", _initial_url(path, {**params, "page": page_number, "pageSize": PAGE_SIZE}), api_key=api_key)
        _results(page)
        try:
            reported_total = int(page["totalPages"])
        except (KeyError, TypeError, ValueError):
            raise RuntimeError("Pluggy page response did not contain a valid totalPages") from None
        if reported_total < 0:
            raise RuntimeError("Pluggy returned a negative totalPages")
        if total_pages is not None and reported_total != total_pages:
            raise RuntimeError("Pluggy totalPages changed during pagination")
        total_pages = reported_total
        capture.append(page)
        page_number += 1


def collect_snapshot(client: PluggyClient, api_key: str, item_ids: list[str]) -> dict[str, Any]:
    snapshot: dict[str, Any] = {"capturedAt": datetime.now(timezone.utc).isoformat(), "items": []}
    for item_id in item_ids:
        item: dict[str, Any] = {
            "itemId": item_id,
            "accountsPages": [],
            "accountCollections": [],
            "investmentPages": [],
        }
        fetch_numbered_pages(client, api_key, "/accounts", {"itemId": item_id}, item["accountsPages"])
        accounts = [account for page in item["accountsPages"] for account in _results(page)]
        for index, account in enumerate(accounts, start=1):
            account_id = account.get("id")
            if not isinstance(account_id, str) or not account_id:
                raise RuntimeError("Pluggy account response did not contain an account id")
            collection: dict[str, Any] = {
                "accountId": account_id,
                "transactionsPages": [],
                "billPages": [],
            }
            fetch_cursor_pages(client, api_key, "/v2/transactions", {"accountId": account_id}, collection["transactionsPages"])
            if account.get("subtype") == "CREDIT_CARD":
                fetch_numbered_pages(client, api_key, "/bills", {"accountId": account_id}, collection["billPages"])
            item["accountCollections"].append(collection)
        fetch_cursor_pages(client, api_key, "/v2/investments", {"itemId": item_id}, item["investmentPages"])
        snapshot["items"].append(item)
    return snapshot


def _records(pages: list[dict[str, Any]]) -> list[dict[str, Any]]:
    return [record for page in pages for record in page.get("results", [])]


def transactions_from(snapshot: dict[str, Any]) -> list[dict[str, Any]]:
    rows: list[dict[str, Any]] = []
    for item in snapshot.get("items", []):
        for account in item.get("accountCollections", []):
            for transaction in _records(account.get("transactionsPages", [])):
                rows.append({**transaction, "accountId": transaction.get("accountId", account.get("accountId"))})
    return rows


def _counter(values: list[Any]) -> dict[str, int]:
    counts = Counter(str(value).strip() if value is not None and str(value).strip() else "UNKNOWN" for value in values)
    return dict(sorted(counts.items()))


def _money(value: Any) -> Decimal:
    try:
        result = Decimal(str(value))
        return result if result.is_finite() else Decimal(0)
    except (InvalidOperation, ValueError):
        return Decimal(0)


def _date_prefix(value: Any) -> str | None:
    if not isinstance(value, str) or len(value) < 10:
        return None
    candidate = value[:10]
    try:
        datetime.strptime(candidate, "%Y-%m-%d")
    except ValueError:
        return None
    return candidate


def build_summary(snapshot: dict[str, Any]) -> dict[str, Any]:
    items = snapshot.get("items", [])
    accounts: list[dict[str, Any]] = []
    all_transactions: list[dict[str, Any]] = []
    bills: list[dict[str, Any]] = []
    investments: list[dict[str, Any]] = []
    card_account_ids: set[str] = set()
    for item in items:
        accounts.extend(_records(item.get("accountsPages", [])))
        investments.extend(_records(item.get("investmentPages", [])))
        account_by_id = {str(row.get("id")): row for row in _records(item.get("accountsPages", []))}
        for account in item.get("accountCollections", []):
            account_id = account.get("accountId")
            account_data = account_by_id.get(str(account_id), {})
            if account_data.get("subtype") == "CREDIT_CARD":
                card_account_ids.add(str(account_id))
            for row in _records(account.get("transactionsPages", [])):
                all_transactions.append({**row, "accountId": row.get("accountId", account_id)})
            bills.extend(_records(account.get("billPages", [])))

    dates = sorted(value for row in all_transactions if (value := _date_prefix(row.get("date"))) is not None)
    card_credits: dict[str, dict[str, Any]] = defaultdict(lambda: {"count": 0, "amountAbsolute": Decimal(0)})
    future_installments = 0
    for row in all_transactions:
        account_id = str(row.get("accountId", ""))
        is_card_transaction = account_id in card_account_ids
        if is_card_transaction and str(row.get("type", "")).upper() == "CREDIT":
            currency = str(row.get("currencyCode") or "UNKNOWN")
            card_credits[currency]["count"] += 1
            card_credits[currency]["amountAbsolute"] += abs(_money(row.get("amount")))
        metadata = row.get("creditCardMetadata")
        if not isinstance(metadata, dict):
            continue
        installment_number = metadata.get("installmentNumber")
        total_installments = metadata.get("totalInstallments")
        if is_card_transaction and str(row.get("status", "")).upper() == "PENDING":
            try:
                if int(total_installments) > int(installment_number):
                    future_installments += 1
            except (TypeError, ValueError):
                pass

    return {
        "capturedAt": snapshot.get("capturedAt"),
        "itemCount": len(items),
        "accountCount": len(accounts),
        "accountTypes": _counter([row.get("subtype") or row.get("type") for row in accounts]),
        "transactions": {
            "count": len(all_transactions),
            "dateRange": {"from": dates[0] if dates else None, "to": dates[-1] if dates else None},
            "statuses": _counter([row.get("status") for row in all_transactions]),
            "types": _counter([row.get("type") for row in all_transactions]),
            "futureInstallmentRecords": future_installments,
            "creditCardCreditsByCurrency": {
                currency: {"count": values["count"], "amountAbsolute": format(values["amountAbsolute"], "f")}
                for currency, values in sorted(card_credits.items())
            },
        },
        "billCount": len(bills),
        "billStatuses": _counter([row.get("status") for row in bills]),
        "investmentCount": len(investments),
        "investmentTypes": _counter([row.get("type") for row in investments]),
        "investmentStatuses": _counter([row.get("status") for row in investments]),
    }


def _transaction_key(row: dict[str, Any]) -> tuple[str, str]:
    return str(row.get("accountId", "")), str(row.get("id", ""))


def _normalized_description(row: dict[str, Any]) -> str:
    value = row.get("descriptionRaw") or row.get("description") or ""
    value = unicodedata.normalize("NFKD", str(value)).encode("ascii", "ignore").decode("ascii").lower()
    return re.sub(r"\s+", " ", value).strip()


def _swap_fingerprint(row: dict[str, Any]) -> tuple[str, str, str, str, str]:
    return (
        str(row.get("accountId", "")),
        str(row.get("amount", "")),
        str(row.get("currencyCode", "")),
        str(row.get("date", "")),
        _normalized_description(row),
    )


def compare_snapshots(previous: dict[str, Any], current: dict[str, Any]) -> dict[str, Any]:
    old_rows = {_transaction_key(row): row for row in transactions_from(previous) if row.get("id")}
    new_rows = {_transaction_key(row): row for row in transactions_from(current) if row.get("id")}
    new_keys, removed_keys = sorted(new_rows.keys() - old_rows.keys()), sorted(old_rows.keys() - new_rows.keys())
    altered: list[dict[str, Any]] = []
    for key in sorted(old_rows.keys() & new_rows.keys()):
        old, new = old_rows[key], new_rows[key]
        changed = sorted(field for field in set(old) | set(new) if old.get(field) != new.get(field))
        if changed:
            altered.append({"accountId": key[0], "id": key[1], "changedFields": changed})

    added_posted: dict[tuple[str, str, str, str, str], list[dict[str, Any]]] = defaultdict(list)
    for key in new_keys:
        row = new_rows[key]
        if str(row.get("status", "")).upper() == "POSTED":
            added_posted[_swap_fingerprint(row)].append(row)
    swaps: list[dict[str, str]] = []
    for key in removed_keys:
        old = old_rows[key]
        if str(old.get("status", "")).upper() != "PENDING":
            continue
        candidates = added_posted.get(_swap_fingerprint(old), [])
        if candidates:
            new = candidates.pop(0)
            swaps.append({"accountId": key[0], "oldPendingId": str(old["id"]), "newPostedId": str(new["id"])})

    return {
        "newIds": [{"accountId": key[0], "id": key[1]} for key in new_keys],
        "removedIds": [{"accountId": key[0], "id": key[1]} for key in removed_keys],
        "altered": altered,
        "possiblePendingToPostedIdSwaps": swaps,
    }


def _write_json(path: Path, value: Any) -> None:
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    path.chmod(0o600)


def _new_run_dir(runs_dir: Path) -> Path:
    run_id = datetime.now(timezone.utc).strftime("run-%Y%m%dT%H%M%SZ-") + uuid.uuid4().hex[:8]
    directory = runs_dir / run_id
    directory.mkdir(parents=True, mode=0o700)
    directory.chmod(0o700)
    return directory


def run(client: PluggyClient, client_id: str, client_secret: str, item_ids: list[str],
        runs_dir: Path = RUNS_DIR, compare_dir: Path | None = None) -> tuple[Path, dict[str, Any]]:
    previous_path = compare_dir / "raw.json" if compare_dir is not None else None
    if previous_path is not None and not previous_path.is_file():
        raise ValueError("Comparison directory does not contain raw.json")
    run_dir = _new_run_dir(runs_dir)
    api_key = client.authenticate(client_id, client_secret)
    snapshot = collect_snapshot(client, api_key, item_ids)
    _write_json(run_dir / "raw.json", snapshot)
    summary = build_summary(snapshot)
    if compare_dir is not None:
        assert previous_path is not None
        previous = json.loads(previous_path.read_text(encoding="utf-8"))
        comparison = compare_snapshots(previous, snapshot)
        _write_json(run_dir / "comparison.json", comparison)
        summary["comparisonCounts"] = {
            "new": len(comparison["newIds"]),
            "removed": len(comparison["removedIds"]),
            "altered": len(comparison["altered"]),
            "possiblePendingToPostedIdSwaps": len(comparison["possiblePendingToPostedIdSwaps"]),
        }
    _write_json(run_dir / "summary.json", summary)
    return run_dir, summary


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Read-only Pluggy snapshot validation; credentials and item IDs come from environment variables.")
    parser.add_argument("--compare", type=Path, help="previous local run directory to compare against")
    args = parser.parse_args(argv)
    try:
        client_id, client_secret, item_ids = required_environment()
        run_dir, summary = run(PluggyClient(), client_id, client_secret, item_ids, RUNS_DIR, args.compare)
    except (ValueError, RuntimeError) as exc:
        print(f"Erro: {exc}", file=sys.stderr)
        return 2
    print(json.dumps(summary, ensure_ascii=False, indent=2, sort_keys=True))
    print(f"Arquivos locais da execução: {run_dir}")
    if args.compare:
        print("IDs detalhados da comparação foram gravados em comparison.json no diretório local ignorado.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
