# Financial Core — modelo de domínio

## Modelo implementado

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
  HOUSEHOLD ||--o{ IMPORT_PROFILE : configures
  FINANCIAL_ACCOUNT o|--o{ IMPORT_PROFILE : may_bind
  HOUSEHOLD ||--o{ IMPORT_BATCH : scopes
  FINANCIAL_ACCOUNT ||--o{ IMPORT_BATCH : receives
  IMPORT_PROFILE ||--o{ IMPORT_BATCH : interprets
  IMPORT_BATCH ||--o{ IMPORT_RECORD : contains
  IMPORT_RECORD o|--o| FINANCIAL_TRANSACTION : identifies_or_creates
  FINANCIAL_ACCOUNT ||--o{ FINANCIAL_SNAPSHOT : observes
  IMPORT_BATCH o|--o{ FINANCIAL_SNAPSHOT : may_supply
  FINANCIAL_SNAPSHOT ||--o{ FINANCIAL_RECONCILIATION_ITEM : reconciles_later
  CREDIT_CARD_STATEMENT ||--o{ CREDIT_CARD_STATEMENT_PURCHASE : includes
  CREDIT_CARD_STATEMENT ||--o{ CREDIT_CARD_STATEMENT_PAYMENT : settles
  FINANCIAL_TRANSACTION ||--o| CREDIT_CARD_STATEMENT_PURCHASE : linked_purchase
  FINANCIAL_TRANSACTION ||--o| CREDIT_CARD_STATEMENT_PAYMENT : payment_event
  FINANCIAL_TRANSFER_MATCH }o--|| FINANCIAL_TRANSACTION : outgoing
  FINANCIAL_TRANSFER_MATCH }o--|| FINANCIAL_TRANSACTION : incoming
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

## Importação CSV (Sprint 2)

- `import_profile`: configuração por household, opcionalmente presa a uma conta. Define delimitador, separadores decimal/de milhar, formato de data, convenção de sinais e mapeamento dos cabeçalhos CSV para campos canônicos (`date`, `processedDate`, `description`, `amount`, `debit`, `credit`, `externalId`).
- `import_batch`: uma tentativa de upload, arquivo (nome seguro e SHA-256), conta, perfil, usuário, versão do parser, estado e contagens. Estados: `PREVIEWED`, `CONFIRMED`, `PARTIAL`, `CANCELLED`, `FAILED`.
- `import_record`: linha numerada com campos originais, interpretação, fingerprint, estado, erro e vínculo opcional à transação existente/criada. Conteúdo bruto guardado como texto reconstruído dos campos CSV; SHA-256 registra a identidade do arquivo original.
- Preview valida sem criar transações. Só lote `CONFIRMED`/`PARTIAL` com linha `IMPORTED`/`DUPLICATE` constitui evidência de arquivo importado; preview e cancelamento não bloqueiam novo envio. Confirmação bloqueia o batch e a conta, revalida duplicidades/IDs externos e cria lançamentos na mesma transação de banco. Duplicidade provável exige inclusão explícita por ID de registro; por padrão não é importada. O processo nunca substitui uma transação nem modifica correções manuais já feitas.
- A API limita o arquivo a 5 MB e a 10.000 linhas. Aceita UTF-8; rejeita conteúdo binário, cabeçalho ausente/duplicado, mapeamentos inexistentes, linha irregular, data/valor inválido e precisão acima do limite. Valores monetários aceitos respeitam 15 dígitos inteiros e até 4 decimais (`NUMERIC(19,4)`). Agrupamentos são verificados antes da normalização; notação científica é aceita apenas quando o resultado respeita esses limites. Logs não contêm conteúdo financeiro.

## Contabilização

- `INCOME` aumenta receita; `EXPENSE` e `CARD_PURCHASE` aumentam despesa.
- `INTERNAL_TRANSFER` não entra em receita/despesa e requer dois postings de mesmo valor, em contas não cartão, um negativo e outro positivo.
- `CARD_BILL_PAYMENT` não entra em despesa e exige saída de conta não cartão e redução da dívida de uma conta de cartão.
- `REFUND` desconta despesa líquida e referencia despesa/compra original.
- `REVERSAL` precisa apontar para transação realizada, ter o mesmo valor e inverter cada posting original.
- Somente transações `POSTED` entram no saldo calculado. `PENDING` e `NEEDS_REVIEW` ficam fora dele.
- O saldo calculado é saldo inicial mais postings realizados. Saldo informado pelo banco e divergência ainda não existem no esquema; serão snapshots na Sprint 3. Snapshot não altera transação.

## Sprint 3 implementada

- `import_batch` diferencia CSV e OFX; importação OFX aceita SGML 1.x/XML 2.x, mantém conteúdo e identificadores externos, permite preview/cancelamento e exige confirmação. FITID e correspondência estrita são reavaliados antes da criação para dedupe cruzada CSV/OFX. OFX `LEDGERBAL` é persistido como snapshot ao confirmar o batch.
- `financial_snapshot` registra conta, instante, saldo informado, origem e batch opcional. Reconciliação usa saldo inicial + postings `POSTED` até a data UTC e retorna valor calculado, diferença assinada/absoluta e explicação; não cria ou altera transações.
- `financial_reconciliation_item` reserva associação de snapshot, registro importado e transação, sem fluxo de reconciliação individual nesta sprint.
- `credit_card_statement` registra ciclo, fechamento, vencimento e saldo informado. Compras `CARD_PURCHASE` podem ser associadas uma vez dentro do ciclo. Pagamentos parciais/totais geram `CARD_BILL_PAYMENT`, com postings de saída bancária e redução da obrigação no cartão; não geram despesa.
- `financial_transfer_match` guarda sugestões, confiança, decisão e transferência substituta. A confirmação exige sessão autorizada, invalida com trilha auditável a saída/entrada anteriores e cria uma transferência interna equivalente; só transações POSTED de despesa/receita, mesmo valor/moeda, contas distintas e intervalo máximo de 3 dias são candidatas. A sugestão usa descrição como sinal adicional e nunca confirma automaticamente.

Parcelamentos e recorrências futuros serão compromissos previstos separados de `financial_transaction` realizado. Orçamentos usarão categorias; Open Finance poderá fornecer novas origens sem alterar contabilização do domínio.

## Dashboard e insights (Sprint 4)

A Sprint 4 não cria modelo financeiro paralelo. Os resultados são leituras derivadas das contas, transações POSTED, postings POSTED, categorias, statements e transações PENDING já existentes. Saldos por conta são saldo inicial mais postings até agora; dados calculados não são persistidos.

Receita e despesa são agregadas uma vez por transação e moeda, sem juntar transações a postings de múltiplas contas. `INCOME` e estorno de renda definem receita líquida. `EXPENSE`, `CARD_PURCHASE`, `FEE` e `CASH_WITHDRAWAL` definem despesa; `REFUND` e estorno reduzem/retificam seu evento referenciado. `INTERNAL_TRANSFER` e `CARD_BILL_PAYMENT` são excluídos dos resultados e fluxo de caixa. Entradas sem categoria ficam no grupo `Sem categoria`; transações de renda não entram no relatório de despesas por categoria.

As contas de uma mesma moeda podem ser agregadas. Valores em moedas diferentes não são somados nem convertidos. O resumo separa saldo de contas não cartão não fechadas, dívida de cartão (incluindo eventual saldo devido em cartão fechado) e posição financeira; saldo negativo em cartão representa crédito a favor. Statements existentes mostram valor declarado, valor pago e restante. Como o domínio ainda não tem statement aberto, o painel apresenta `unbilledBalanceEstimate`: saldo devedor atual menos faturas fechadas ainda em aberto, limitado a zero, como estimativa identificada e não obrigação confirmada.

Evolução mensal sempre retorna 12 meses até o mês atual por moeda conhecida, preenchendo períodos sem eventos com zero. Percentual de comparação é `null` quando o resultado líquido de referência é zero. Datas de transação são comparadas como datas de calendário; filtros `startDate` e `endDate` são inclusivos. O período padrão é o mês calendário atual até hoje em `America/Sao_Paulo`.
