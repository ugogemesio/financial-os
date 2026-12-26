# Plano de implementação

## Restrições do projeto

- Sem serviços pagos; execução local com Docker Compose e PostgreSQL.
- Spring Boot e Java 21. O host pode usar a imagem local `maven:3.9.11-eclipse-temurin-21-alpine` para testes.
- Open Finance real será investigado à parte; sem contratação nesta fase.
- React/TypeScript, Redis, Kafka, cloud e LLM não fazem parte do escopo desta etapa.

## Sprint 1 — Financial Core (concluída)

- Entidades/tabelas: `FinancialAccount`, `TransactionCategory`, `Merchant`, `FinancialTransaction`, `TransactionPosting` e `TransactionChangeAudit`.
- Migrações Flyway V4 e V5; escopo por household reforçado com chaves compostas no PostgreSQL e autorização no backend.
- API local para contas, categorias, merchants, transações e postings.
- Saldo calculado deriva do saldo inicial e postings `POSTED`; não existe saldo bancário informado nem reconciliação ainda.
- Transferência tem postings de saída/entrada e não entra em despesa. Compra de cartão entra uma vez; pagamento da fatura reduz banco e dívida sem criar despesa. Reembolso e estorno reduzem despesa líquida conforme vínculo original.
- Auditoria de alteração manual de categoria, merchant e valor, preservando descrição e `original_amount`.
- Testes de isolamento por household, transferências, cartão, reembolso, estorno, saldo e auditoria.

## Sprint 2 — Importação CSV (concluída)

- Adicionar `ImportBatch`, `ImportRecord` e `ImportProfile`.
- Implementar seleção e validação da conta no backend, mapeamento configurável de colunas, preview de amostras, cancelamento sem gravar transações, validação de datas/valores/sinais e deduplicação.
- Preservar conteúdo bruto por registro e histórico de tentativas; suportar retomada/reprocessamento sem substituir correções manuais.
- Testar arquivo repetido, ID externo conflitante, duplicidade provável, linha inválida, cancelamento e isolamento por household.

### API CSV entregue

- `POST /api/households/{householdId}/import-profiles` cria perfil; `GET` lista perfis.
- `POST /api/households/{householdId}/imports/csv/preview?accountId={id}&profileId={id}` com multipart `file` registra tentativa e amostra, sem gerar transações.
- `GET /api/households/{householdId}/imports/{batchId}` consulta resumo/amostra; `GET .../{batchId}/records` lista todas as linhas.
- `POST .../{batchId}/confirm` confirma. Corpo opcional `{"includePossibleDuplicateRecordIds":["..."]}` importa explicitamente linhas sinalizadas. `POST .../{batchId}/cancel` cancela preview.
- Linha normal de débito vira `EXPENSE`; crédito vira `INCOME`; em cartão, compra a débito vira `CARD_PURCHASE` e crédito exige revisão/vínculo futuro. Isso evita converter um crédito de cartão em receita sem contexto de estorno/reembolso.
- Reenvio só é deduplicado contra lotes concluídos com linhas importadas/duplicadas. Previews não confirmados e cancelados não bloqueiam; confirmação serializa por batch e conta e é atômica.
- Parser monetário valida grupos, notação científica, até 15 dígitos inteiros e até 4 decimais, sem aceitar valores que excedam `NUMERIC(19,4)`.

## Sprint 3 — OFX, reconciliação e cartão

- Importação local de OFX SGML 1.x/XML 2.x com preview, registro bruto, FITID, duplicidade cruzada e confirmação explícita em `POST /api/households/{householdId}/imports/ofx/preview` e `POST .../{batchId}/confirm`.
- Snapshot manual em `POST /api/households/{householdId}/accounts/{accountId}/snapshots`; histórico por `GET` e conciliação por `GET .../{snapshotId}/reconciliation`. O saldo calculado usa saldo inicial e postings `POSTED` com data até a observação; divergências não corrigem o ledger.
- Ciclo de cartão em `/api/households/{householdId}/card-statements`: criar fatura, associar compra no período e registrar pagamentos parciais/totais com transações `CARD_BILL_PAYMENT` do Financial Core.
- Pareamento de contas próprias em `/api/households/{householdId}/transfer-matches`: heurística sugere, usuário confirma/rejeita; confirmação cria transferência interna e audita status das duas transações originais.
- Migração Flyway aditiva V8; testes de integração da Sprint 3 e regressão da suíte anterior executados com `docker compose --profile test run --rm api-tests`.

## Sprint 4 — Dashboard & Financial Insights API

- API exclusivamente de leitura; sem duplicar estado financeiro nem expor entidades JPA.
- Resumo e comparações por moeda; saldos calculados por conta; fluxo diário/semanal/mensal; últimos 12 meses com lacunas preenchidas; despesas agrupadas por categoria, incluindo `Sem categoria`.
- Últimas transações paginadas com filtros; visão de cartões com statements e pagamentos; compromissos de statements a vencer e transações PENDING existentes, classificadas por `state=UPCOMING|OVERDUE|COMMITMENT` e `valueClass=PENDING|COMMITMENT`, sem truncamento fixo de linhas.
- Consultas SQL sempre filtradas por household. Agregações de receita/despesa operam em transações únicas, saldos operam em postings; nenhuma conversão cambial.
- Índices parciais de consulta em V9/V10 para transações POSTED/PENDING por household e data, vencimentos de statements abertos e lookup de reversões.
- Documentação detalhada em `DASHBOARD_API.md`.

## Critério de avanço

Executar `docker compose --profile test run --rm api-tests` após cada sprint. Não iniciar a sprint seguinte enquanto qualquer teste crítico da sprint atual falhar.
