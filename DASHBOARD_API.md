# Dashboard & Financial Insights API

Base: `/api/households/{householdId}/dashboard`. All routes require an authenticated household member and return only that household's data. Monetary values are JSON decimal numbers backed by PostgreSQL `NUMERIC(19,4)` and Java `BigDecimal`.

## Datas, moedas e semântica contábil

- `startDate`/`endDate` are ISO `YYYY-MM-DD`, inclusive. Both omitted means first day of the current calendar month through today; if only one is supplied, the other is the first/current day of that end month or today. Calendar `today` uses `America/Sao_Paulo`.
- Transaction dates are calendar dates stored by the financial domain; no time-zone conversion is applied to them. Weekly flow starts on Monday.
- Results are grouped by currency. BRL and EUR are never added together and no exchange rate is applied.
- Only `POSTED` transactions contribute to realized amounts and current balances. Account balances are opening balance plus `POSTED` postings; pending and review transactions do not change them.
- Income is `INCOME` less a posted reversal of income. Expenses are `EXPENSE`, `CARD_PURCHASE`, `FEE` and `CASH_WITHDRAWAL`, offset by `REFUND` and posted reversals of those expense events. A refund/reversal is attributed to the referenced event's category when its own category is absent.
- `INTERNAL_TRANSFER` and `CARD_BILL_PAYMENT` do not count as income or expense. Aggregates read one row per financial transaction, so two postings do not double a transfer or statement payment.
- A positive credit-card calculated balance is debt. A negative balance is credit in favor of the household. Household financial position is non-card account balances minus signed card balances, calculated separately for each currency.
- Expense categories include the group `Sem categoria`; income and zero-net category totals are not listed.

## Rotas

### `GET /summary`

Optional: `startDate`, `endDate`.

Returns per-currency non-closed non-card account balance, card debt (including closed cards with a remaining balance), net financial position, realized income, realized expenses and result. Also returns active-account count and a comparison with the immediately preceding period of equal inclusive length. `changePercent` is `null` when the previous net result is zero.

```json
{
  "startDate": "2026-12-01",
  "endDate": "2026-12-31",
  "comparisonStartDate": "2026-10-31",
  "comparisonEndDate": "2026-11-30",
  "byCurrency": [{
    "currency": "BRL", "accountBalance": 12500.00, "cardDebt": 850.00,
    "financialPosition": 11650.00, "realizedIncome": 7000.00,
    "realizedExpenses": 3200.00, "netResult": 3800.00
  }],
  "activeFinancialAccounts": 3,
  "previousPeriodComparison": [{
    "currency": "BRL", "currentNetResult": 3800.00, "previousNetResult": 3000.00,
    "change": 800.00, "changePercent": 26.67
  }]
}
```

The example values are illustrative.

### `GET /accounts`

Returns all household accounts with `id`, `name`, `type`, optional `institutionName`, `currency`, `openingBalance`, calculated balance, account status and last date with a `POSTED` posting. The balance is derived on read, not stored by the dashboard.

### `GET /cash-flow`

Optional: `startDate`, `endDate`, `grouping=DAILY|WEEKLY|MONTHLY` (default `MONTHLY`). Returns only intervals with nonzero realized income or expense; transfer/payment-only periods are omitted. Each interval has `startDate`, `currency`, `realizedIncome`, `realizedExpenses` and `netResult`.

### `GET /monthly-evolution`

Returns 12 calendar months through the current month, separately per known account currency. Missing months are zero-filled. Each row has `month` (first day), currency, realized income, expenses, net result and `changePercentFromPreviousMonth`; percentage is `null` if previous month's net is zero.

### `GET /expenses-by-category`

Optional: `startDate`, `endDate`. Returns category ID (null for `Sem categoria`), category name, currency, net total, distinct transaction count and percent of that currency's net expenses. Transactions are counted once, regardless of posting count.

### `GET /recent-transactions`

Optional filters: `accountId`, `categoryId`, `type`, inclusive `startDate`/`endDate`; pagination `page` (default 0), `size` (default 20, maximum 100); `sort=date|amount` (default `date`), `direction=asc|desc` (default `desc`). Invalid pagination/sort or reversed dates return 400. Response has `items`, `page`, `size`, `totalElements` and `totalPages`. Items include transaction ID, original description, merchant/category, account, amount, currency, date, type and status. The selected sort field is followed by `created_at DESC` and transaction ID ascending to keep page boundaries stable when primary sort values and timestamps tie.

### `GET /credit-cards`

Returns each credit-card account (including inactive/closed cards) with signed calculated balance, positive current debt, account status, statements and total remaining statements due from today. `closedStatements` includes stored closed/partially-paid/paid statement records with declared balance, paid amount, remaining balance, cycle, closing date and due date. The domain does not store a separate open statement: `unbilledBalanceEstimate` is only `max(0, current signed debt - sum of remaining stored statements)` and is explicitly an estimate, not a confirmed invoice or new obligation.

### `GET /upcoming`

Returns obligations already represented in the domain: unpaid or partially paid card statements with a positive remaining balance are returned regardless of whether their due date is past or future. A statement due before today has `state=OVERDUE`; one due today or later has `state=COMMITMENT`. All statements keep `valueClass=COMMITMENT`, and `amount` is the remaining balance after payments. Paid statements and statements with no remaining balance are excluded. Every existing `PENDING` transaction is also returned (`valueClass=PENDING`, with its transaction type); a pending transaction dated today or later has `state=UPCOMING`, and one dated before today has `state=OVERDUE`. Results are sorted by due date, kind and ID. There is no fixed row limit, so overdue items and future commitments cannot hide one another. There are no recurring or forecasted amounts. Posted movements are not repeated here.

## Avaliação das consultas

Foi executado `EXPLAIN (ANALYZE, BUFFERS)` no PostgreSQL 17 local com dados temporários e revertidos ao fim da transação: 20.001 transações POSTED base, 500 REVERSAL e 250 PENDING em um household. O agregado recursivo retornou em aproximadamente 21,7 ms, lendo 838 buffers já em cache. O plano usou `ix_financial_transaction_posted_reversal_target` na expansão da CTE. A consulta de pendências usou `ix_financial_transaction_pending_household_date`, percorreu 250 linhas e ordenou por data, criação e ID em cerca de 0,2 ms.

O índice POSTED de V9 não foi escolhido nesse plano: o filtro de período é aplicado depois da CTE para preservar reversões cuja transação referenciada pode estar fora do período, e a leitura de grande parte do household favoreceu scan sequencial. Nesse volume local não houve custo mensurável que justifique mudar a CTE e arriscar a semântica de estornos. O resumo executa agregados separados para o período atual e o anterior; os endpoints não fazem consultas por conta/categoria individual. `upcoming` retorna todas as pendências sem limite fixo para não omitir vencidos ou futuros; households com volumes muito grandes podem futuramente precisar de paginação explícita.

## Authentication and errors

The `householdId` path parameter is checked against the authenticated membership before every query. A nonexistent household or a household without the caller's membership is not exposed. Invalid date ranges and pagination filters return HTTP 400.
