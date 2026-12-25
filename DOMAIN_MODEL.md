# Financial Core — modelo de domínio

## Modelo implementado na Sprint 1

```mermaid
erDiagram
  HOUSEHOLD ||--o{ FINANCIAL_ACCOUNT : owns
  HOUSEHOLD ||--o{ TRANSACTION_CATEGORY : defines
  HOUSEHOLD ||--o{ MERCHANT : recognizes
  HOUSEHOLD ||--o{ FINANCIAL_TRANSACTION : scopes
  FINANCIAL_ACCOUNT ||--o{ FINANCIAL_TRANSACTION : source_account
  FINANCIAL_TRANSACTION ||--|{ TRANSACTION_POSTING : changes_balance
  FINANCIAL_ACCOUNT ||--o{ TRANSACTION_POSTING : receives_posting
  TRANSACTION_CATEGORY o|--o{ FINANCIAL_TRANSACTION : classifies
  MERCHANT o|--o{ FINANCIAL_TRANSACTION : identifies
  FINANCIAL_TRANSACTION o|--o| FINANCIAL_TRANSACTION : reversal_of
  FINANCIAL_TRANSACTION ||--o{ TRANSACTION_CHANGE_AUDIT : audited_changes
  HOUSEHOLD ||--o{ TRANSACTION_CHANGE_AUDIT : scopes
```

`financial_transaction` é o evento econômico. `transaction_posting` registra seu efeito em cada conta. Despesa e compra de cartão normalmente têm um posting; transferência e pagamento de fatura têm dois. Todo lançamento contém `household_id` e possui chaves estrangeiras compostas para assegurar que transação, conta e household coincidam.

## Tabelas atuais

- `financial_account`: tipo (`CURRENT`, `SAVINGS`, `PAYMENT`, `CASH`, `CREDIT_CARD`, `INVESTMENT`), instituição, nome personalizado, moeda, saldo inicial, abertura e status.
- `transaction_category`: nome, nome normalizado e tipo `INCOME` ou `EXPENSE`, sempre pertencente a um household.
- `merchant`: nome e forma normalizada, escopados por household.
- `financial_transaction`: household, conta de origem, data da transação, data de processamento opcional, descrição original imutável, descrição normalizada, merchant, valor atual, `original_amount` imutável, moeda, tipo, status, categoria, fonte, identificador externo/namespace e vínculo de estorno.
- `transaction_posting`: household, transação, conta e `balance_delta` assinado.
- `transaction_change_audit`: household, transação, usuário, campo, valor anterior, valor novo e instante da alteração. Registra apenas identificadores de categoria/merchant ou valores; não copia payload bancário para logs.

Os valores usam `NUMERIC(19,4)`. O valor da transação é positivo. O sinal do posting indica efeito sobre o saldo daquela conta: positivo aumenta saldo de ativo ou dívida do cartão; negativo reduz saldo de ativo ou dívida do cartão. Para cartão, saldo inicial positivo representa dívida inicial.

## Contabilização

- `INCOME` aumenta receita; `EXPENSE` e `CARD_PURCHASE` aumentam despesa.
- `INTERNAL_TRANSFER` não entra em receita/despesa e requer dois postings de mesmo valor, em contas não cartão, um negativo e outro positivo.
- `CARD_BILL_PAYMENT` não entra em despesa e exige saída de conta não cartão e redução da dívida de uma conta de cartão.
- `REFUND` desconta despesa líquida e referencia despesa/compra original.
- `REVERSAL` precisa apontar para transação realizada, ter o mesmo valor e inverter cada posting original.
- Somente transações `POSTED` entram no saldo calculado. `PENDING` e `NEEDS_REVIEW` ficam fora dele.
- O saldo calculado é saldo inicial mais postings realizados. Saldo informado pelo banco e divergência ainda não existem no esquema; serão snapshots na Sprint 3. Snapshot não altera transação.

## Evolução planejada

### Sprint 2

- `import_batch`: arquivo/tentativa, conta selecionada, formato, hash, versão do parser, estado, contagens e operador.
- `import_record`: número de registro, conteúdo bruto, campos lidos, identificador externo, resultado, eventual transação associada e erro.
- `import_profile`: household, conta e mapeamento de cabeçalhos, delimitador, separador decimal e datas CSV.
- Preview valida dados e duplicidades antes de confirmação; cancelar não cria transações.

### Sprint 3

- `financial_snapshot`: conta, data/hora da observação, saldo informado, origem e referência opcional a batch. Divergência será calculada contra saldo inicial e postings até a data, sem reparo automático.
- `credit_card_statement`: conta de cartão, referência de período, fechamento, vencimento, saldo da fatura e status. Compras continuam sendo despesas; pagamento e pagamentos parciais reduzem a obrigação e não repetem despesa.
- Pareamento de transferências usará postings nas contas e referências importadas, preservando ambos os registros de origem.

Parcelamentos e recorrências futuros serão compromissos previstos separados de `financial_transaction` realizado. Orçamentos usarão categorias; Open Finance poderá fornecer novas origens sem alterar contabilização do domínio.
