# Pluggy M1 validation tool

This script is an exploratory, read-only collector. It does not create/update Items, import transactions, or call the Financial Core. It obtains a short-lived API key with `POST /auth`; product data is requested with GET endpoints only. Authentication responses and API keys are never written to disk or printed.

## Endpoints checked against the current Pluggy API documentation

- `POST /auth` with `clientId` and `clientSecret`; use the returned API key in `X-API-KEY`.
- `GET /accounts?itemId=...&page=...&pageSize=500` for accounts. The script reads through `totalPages`.
- `GET /v2/transactions?accountId=...` for every returned account. It follows the response's `next` query string exactly until `next` is `null`.
- `GET /bills?accountId=...&page=...&pageSize=500` for credit-card accounts. The script reads through `totalPages`.
- `GET /v2/investments?itemId=...` for each item. It follows `next` until `null`.

Official references: [authentication](https://v2.docs.pluggy.ai/en/docs/authentication), [accounts list](https://v2.docs.pluggy.ai/pt/reference/account/accounts-list), [transaction cursor list](https://v2.docs.pluggy.ai/en/reference/transaction/transactions-list-by-cursor), [bills list](https://v2.docs.pluggy.ai/en/reference/bill/bills-list), [investment cursor list](https://v2.docs.pluggy.ai/en/reference/investment/investments-list-by-cursor), [pagination basics](https://v2.docs.pluggy.ai/en/reference/basic-concepts).

## Configure and run

The script reads only these environment variables. It has no command-line options for secrets or item IDs and does not load `.env` files.

```bash
export PLUGGY_CLIENT_ID='your-client-id'
export PLUGGY_CLIENT_SECRET='your-client-secret'
export PLUGGY_ITEM_IDS='item-id-one,item-id-two'
python3 tools/pluggy/validate.py
```

Each run creates a new directory under `.local/pluggy-runs/`. `raw.json` contains the unmodified product response pages and is intentionally sensitive; the directory is Git-ignored and created with owner-only permissions. `summary.json` contains aggregate counts, transaction date range, statuses/types, pending installment count and card credits by currency, without names, descriptions, account numbers or transaction IDs. A future installment record is a PENDING credit-card transaction whose `creditCardMetadata.totalInstallments` exceeds `installmentNumber`. Card credit totals count Pluggy transactions with `type=CREDIT` and show the absolute value by currency; this follows Pluggy's documented credit-card sign convention and does not classify the accounting meaning of a transaction. Monetary values remain grouped by currency.

To compare a new run with an earlier local run:

```bash
python3 tools/pluggy/validate.py --compare .local/pluggy-runs/run-YYYYMMDDTHHMMSSZ-xxxxxxxx
```

The new run receives `comparison.json` with new, removed and altered transaction IDs and conservative possible `PENDING`→`POSTED` ID-swap candidates. This file is also local and sensitive. A possible swap is only reported when account, amount, currency, date and normalized description match; it is a review hint, not proof.

## Offline tests

The tests use only fictional payloads and replace all network access:

```bash
python3 -m unittest discover -s tools/pluggy -p 'test_*.py' -v
```

Do not put real credentials, item IDs, raw response files or comparison files in Git. This tool does not verify the M1 exit criterion against official statements and does not mark M1 complete.
