# Arquitetura

## Decisão

Monólito modular em Java 21, Spring Boot, Maven e PostgreSQL. O domínio não conhece APIs de fornecedores. Persistência relacional com Flyway como fonte do esquema. React/TypeScript/Vite será cliente separado quando a fundação da API estiver estável. Redis fica fora do MVP até existir necessidade medida de cache, fila ou coordenação.

## Módulos

```mermaid
flowchart LR
  UI[React web] --> API[API / Security]
  API --> IAM[Identity & Household]
  API --> Finance[Financial Core]
  Finance --> Import[Import / Provider ports]
  Import --> Adapters[CSV / OFX local]
  Finance --> Intelligence[Recurring Intelligence]
  Finance --> Planning[Budgets & Forecasts]
  API --> Copilot[Financial Copilot]
  Copilot --> Finance
  IAM --> DB[(PostgreSQL)]
  Finance --> DB
  Import --> DB
  Intelligence --> DB
  Planning --> DB
  Copilot --> DB
```

Dependências apontam para dentro: `api` coordena casos de uso; os módulos de domínio definem contratos; adaptadores externos implementam portas. Nenhum provedor ou LLM calcula saldo/projeção autoritativa.

## Isolamento e identidade

Usuários podem pertencer a households via membership. Registros financeiros têm `household_id`; cada operação de aplicação obtém o household autorizado do contexto autenticado e filtra por ele. Não aceitar `household_id` arbitrário do cliente. Na etapa de SaaS, considerar Row Level Security como defesa adicional, após validação operacional.

## Integrações

Porta `FinancialDataProvider` para conexão, contas, transações, saldo e desconexão. Importadores OFX/CSV e sandbox vêm antes de conectores de produção. Normalização preserva payload/descrição de origem com minimização, referência externa e chave idempotente. Adaptadores Open Finance ficam em infraestrutura e traduzem para os comandos internos.

O modo inicial é inteiramente local: API e PostgreSQL no computador do usuário, sem serviços pagos. Nesta entrega, a importação CSV é local e não chama fornecedores externos. O conector de produção fica condicionado à validação de acesso Open Finance real sem cobrança e dos requisitos para atuar como instituição receptora. Sandbox não representa conexão de produção.

O Financial Core separa o evento `FinancialTransaction` dos seus `TransactionPosting`. Assim, transferência e liquidação de cartão registram efeitos nas contas sem serem classificadas como despesa/receita. A soma de saldo calculado considera apenas postings de transações `POSTED`; saldo informado pelo banco será uma observação em snapshot, nunca um ajuste automático no ledger.

Importações CSV usam `ImportProfile` para interpretar cada formato e `ImportBatch`/`ImportRecord` para registrar tentativas, linhas brutas e resultados. O preview só persiste a tentativa e os registros interpretados; transações só são criadas após confirmação explícita. Só uma importação `CONFIRMED`/`PARTIAL` com linha `IMPORTED`/`DUPLICATE` conta como replay anterior. Confirmações bloqueiam o batch e a conta dentro de uma transação, revalidam os replays e fazem rollback integral em caso de falha. Hash SHA-256 do arquivo, ID externo e semelhança de data/valor/descrição apoiam idempotência e sinalização de duplicidades. Valores importáveis respeitam `NUMERIC(19,4)`; agrupamento, escala e magnitude são validados antes de gravar. Toda operação valida a sessão, membership e household da conta no backend. O arquivo é tratado como texto UTF-8, não é executado e não é escrito em logs.

OFX usa o mesmo fluxo de batch/record e confirmation explícita. O adaptador local aceita OFX bancário SGML 1.x e XML 2.x, lê encodings declarados comuns (incluindo Windows-1252), retém o registro original e trata o FITID como identificador externo com escopo da conta. Duplicidade entre CSV e OFX é revalidada na confirmação por identificador e por correspondência estrita. `LEDGERBAL` vira snapshot no momento da confirmação, nunca posting.

Snapshots são observações imutáveis e idempotentes. A conciliação calcula saldo inicial mais postings `POSTED` até a data UTC observada e retorna a divergência; ela não altera o ledger. A tabela `financial_reconciliation_item` reserva o vínculo explícito entre snapshot, registro importado e transação para conciliação individual futura.

Faturas de cartão guardam ciclo, fechamento, vencimento e saldo declarado; vínculos com compras e pagamentos são referências administrativas e não criam postings por si. Pagamentos parciais/totais criam `CARD_BILL_PAYMENT` no Financial Core e reduzem banco e saldo devedor do cartão, sem repetir despesa da compra. Sugestões de transferência própria são heurísticas locais; somente confirmação do usuário substitui transações de entrada/saída por um `INTERNAL_TRANSFER`, mantendo o efeito de saldo e auditando o status das transações substituídas.

O dashboard é uma API de leitura, sem novas entidades de estado. Agregações financeiras consultam `financial_transaction` (uma linha por evento) e usam SQL por household/moeda; postings só são usados para saldo por conta. Valores de moedas distintas permanecem separados. A lista paginada de movimentações usa filtros SQL e ordenação por campos permitidos, sem carregar todas as transações em memória. Compromissos pendentes são classificados como `UPCOMING` ou `OVERDUE`; faturas não pagas mantêm `valueClass=COMMITMENT` e `state=COMMITMENT`. O endpoint não trunca pendências em um limite fixo, evitando ocultar vencidos ou futuros.

## Persistência e valores

Dinheiro usa `NUMERIC(19,4)` no banco e `BigDecimal` no Java. Datas de transação são `DATE`; timestamps de integração usam UTC. Transações realizadas, compromissos futuros e projeções são registros/tipos distintos. Migrações Flyway são aditivas e versionadas.

## Operação local e cloud

Compose inicia PostgreSQL para desenvolvimento. Configuração por variáveis de ambiente; segredos não entram no Git. Em cloud: PostgreSQL gerenciado, TLS, backups testados, armazenamento de segredos gerenciado, métricas Actuator/Micrometer e logs sem dados financeiros sensíveis.
