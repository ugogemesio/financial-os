# Modelo inicial de domínio

## Entidades e relações

```mermaid
erDiagram
 USER ||--o{ HOUSEHOLD_MEMBER : joins
 HOUSEHOLD ||--o{ HOUSEHOLD_MEMBER : includes
 HOUSEHOLD ||--o{ BANK_CONNECTION : owns
 HOUSEHOLD ||--o{ ACCOUNT : owns
 BANK_CONNECTION ||--o{ ACCOUNT : provides
 ACCOUNT ||--o{ TRANSACTION : records
 HOUSEHOLD ||--o{ CATEGORY : defines
 HOUSEHOLD ||--o{ MERCHANT : recognizes
 CATEGORY ||--o{ TRANSACTION : classifies
 MERCHANT ||--o{ TRANSACTION : identifies
 HOUSEHOLD ||--o{ RECURRING_SERIES : detects
 RECURRING_SERIES ||--o{ RECURRING_OCCURRENCE : predicts
 HOUSEHOLD ||--o{ INSTALLMENT_PLAN : tracks
 HOUSEHOLD ||--o{ BUDGET : plans
 HOUSEHOLD ||--o{ FINANCIAL_SNAPSHOT : captures
 USER ||--o{ AUDIT_LOG : acts
```

## Tabelas iniciais (fase 1)

- `app_user`: id UUID, e-mail normalizado único, hash de senha (quando credenciais locais forem habilitadas), status, timestamps.
- `household`: id UUID, nome, moeda padrão BRL, timestamps.
- `household_member`: household, user, papel (OWNER/ADMIN/MEMBER/VIEWER), estado e timestamps; unique (household_id,user_id).
- `audit_log`: id, household opcional, actor opcional, ação, tipo/id de alvo, timestamp e metadados permitidos. Nunca guardar tokens, senhas ou conteúdo bancário completo.

Todas as próximas entidades financeiras levam `household_id`. Conexão armazena apenas referência/token cifrado do provedor, com rotação e acesso restrito. Transação guarda valor decimal assinado ou valor + direção claramente definida, moeda, data, status (POSTED/PENDING), tipo, origem, descrição original, merchant/category opcionais, external id e `idempotency_key` única por conexão. Transferências próprias são ligadas por `transfer_group_id`; pagamento de cartão não conta como despesa se compras individuais foram importadas.

Parcelamento registra plano, principal, quantidade, parcela atual e calendário de ocorrências futuras; futuras são compromissos previstos, nunca transações realizadas. Recorrência detectada guarda frequência, valor esperado, dispersão histórica, próxima data, confiança e estado de confirmação; cada ocorrência pode referenciar transação ou ser prevista.

## Regras de integridade

- Isolamento por household em todo acesso e associação; integridade referencial composta quando necessário.
- Importação idempotente por `(connection_id, external_id)` e hash de fallback documentado para CSV/OFX.
- Dados originais não são sobrescritos pela classificação; correções manuais têm precedência e autoria.
- Decimal exato em cálculos; arredondamento apenas em apresentação/contrato definido.
- Snapshot é fotografia temporal, não substitui ledger.
