# Plano de implementação

## Restrições do projeto

- Sem serviços pagos; execução local com Docker Compose e PostgreSQL.
- Spring Boot e Java 21. O host pode usar a imagem local `maven:3.9.11-eclipse-temurin-21-alpine` para testes.
- Open Finance real será investigado à parte; sem contratação nesta fase.
- React/TypeScript, Redis, Kafka, cloud, LLM e dashboard não fazem parte do escopo atual.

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

- Importação OFX e pareamento de transferências entre registros das contas próprias.
- `FinancialSnapshot` para saldo informado; calcular divergência em uma data sem modificar transações ou somar de novo movimentos já importados.
- Preparar `CreditCardStatement` com fechamento, vencimento, saldo devedor e pagamentos parciais, sem replicar despesas das compras.
- Testar repetição de períodos/arquivos, saldo inicial versus calculado versus informado, divergência, estornos e pagamentos parciais.

## Critério de avanço

Executar `docker compose --profile test run --rm api-tests` após cada sprint. Não iniciar a sprint seguinte enquanto qualquer teste crítico da sprint atual falhar.
