# Financial OS — Roadmap Oficial

**Versão 4.0 — Revisado em 26/12/2026**

**Contexto:** projeto de uso pessoal.

## 1. Visão do produto

Construir um sistema pessoal de gestão financeira que permita abrir uma única aplicação e visualizar Nubank, Mercado Pago e Itaú atualizados, sem precisar lançar movimentações manualmente.

O Financial OS deverá centralizar:

- Contas bancárias e saldos.
- Cartões de crédito e faturas.
- Receitas, despesas e transferências.
- Movimentações pendentes e efetivadas.
- Planejamento financeiro.
- Patrimônio e investimentos.

O sistema deve oferecer uma visão confiável da vida financeira, preservando a origem dos dados, as correções manuais e a integridade contábil.

**Objetivo principal:** automatizar a coleta e a organização dos dados financeiros sem perder o controle sobre o que entra no sistema.

---

## 2. Estado atual do projeto

| Entrega | Situação |
|---|---|
| Sprint 1 — Financial Core | Concluída |
| Sprint 2 — Importação CSV | Concluída |
| Sprint 3 — OFX e reconciliação | Concluída |
| Sprint 4 — Dashboard API | Concluída |
| PR #5 — Correções do dashboard | Mesclado |
| Frontend | Ainda não iniciado |
| Integração Pluggy | Ainda não implementada |

**Base técnica atual:**
- Java 21 e Spring Boot.
- PostgreSQL e Flyway.
- Monólito modular.
- Ledger financeiro com postings e auditoria.
- Importação CSV e OFX.
- Reconciliação.
- API de dashboard.
- Testes automatizados.

O backend existente é a fonte de verdade do projeto. Nenhuma integração externa deve substituir ou modificar diretamente suas regras contábeis.

---

## 3. Princípios e regras fundamentais

Estas regras são obrigatórias em todas as fases.

### Integridade financeira

1. Transferências próprias não são receitas nem despesas.
2. Compra no cartão é reconhecida como despesa uma única vez.
3. Pagamento de fatura liquida uma obrigação, sem duplicar a despesa.
4. Estornos e reembolsos devem manter referência à movimentação original.
5. Moedas diferentes nunca devem ser somadas sem conversão explícita.
6. Transações pendentes não entram no saldo contabilizado.
7. Parcelas futuras não podem ser confundidas com despesas já efetivadas.

### Integridade da sincronização

1. Sincronizar duas vezes os mesmos dados não pode gerar duplicidades.
2. Correções manuais nunca são sobrescritas silenciosamente.
3. Alterações ou remoções informadas pelo banco precisam ser auditadas.
4. Conflitos entre alterações bancárias e manuais devem ir para revisão.
5. Toda movimentação deve preservar sua origem.
6. Dados externos precisam ser validados antes de entrar no Financial Core.
7. A sincronização não deve gerar ajustes automáticos no ledger para forçar igualdade com o saldo bancário.

### Segurança e arquitetura

1. Nenhuma credencial ou dado bancário sensível no Git.
2. Nenhum dado financeiro sensível em logs.
3. A Pluggy deve ficar atrás de um adaptador.
4. CSV e OFX continuam disponíveis como alternativas.
5. PostgreSQL permanece como fonte de verdade.
6. Monólito modular primeiro; microsserviços somente com justificativa concreta.
7. Decisões arquiteturais relevantes devem ser documentadas em ADRs.
8. Toda funcionalidade financeira deve ter testes automatizados.

---

# 4. Roadmap de execução

A execução será organizada em seis marcos principais.

Cada marco tem um critério de saída obrigatório. Não se deve avançar apenas porque a implementação terminou: é necessário comprovar que o resultado funciona.

## M1 — Validação dos dados bancários

**Objetivo:** descobrir exatamente o que a Pluggy entrega antes de implementar qualquer integração com o Financial Core.

### Atividades

- Conectar Nubank, Mercado Pago e Itaú no Meu Pluggy.
- Criar script exploratório somente leitura.
- Autenticar e listar os itens conectados.
- Consultar contas e transações.
- Seguir a paginação até o fim.
- Salvar respostas JSON brutas fora do Git.
- Gerar resumos sem informações pessoais.
- Identificar diferenças entre os dados recebidos e os extratos oficiais.

### Investigações obrigatórias

**Identidade e duplicidade**
- Identificadores externos das transações.
- Estabilidade dos IDs entre sincronizações.
- Comportamento dos IDs quando uma transação muda de pendente para efetivada.
- Possibilidade de a mesma movimentação aparecer em mais de uma fonte.

**Datas e estados**
- Data da compra.
- Data de processamento.
- Data de efetivação.
- Data de vencimento.
- Status e transições de status.

**Cartões**
- Compras parceladas.
- Parcelas futuras.
- Créditos e débitos.
- Pagamentos de fatura.
- Estornos e reembolsos.
- Diferença entre movimentação do cartão e movimentação da conta bancária.

**Produtos bancários**
- Contas correntes.
- Contas de pagamento.
- Caixinhas e cofrinhos.
- Saldos disponíveis e contábeis.
- Produtos que aparecem como contas ou posições de investimento.

### Critério de saída

Um mês fechado de cada instituição deve bater com o extrato bancário e a fatura correspondente.

Diferenças precisam estar documentadas e explicadas.

**Entrega:** relatório de validação da Pluggy, exemplos anonimizados e mapeamento dos campos relevantes.

Nenhuma gravação no Financial Core nesta fase.

---

## M2 — Proteção e recuperação dos dados

**Objetivo:** garantir que os dados financeiros possam ser recuperados antes de iniciar a sincronização automática.

### Atividades

- Configurar backup automático do PostgreSQL.
- Cifrar os backups.
- Manter credenciais fora do repositório.
- Definir retenção dos backups.
- Documentar o procedimento de restauração.
- Testar a recuperação em um banco vazio.
- Verificar a integridade dos dados restaurados.

### Critério de saída

Uma restauração completa deve ser realizada com sucesso em uma instância vazia do PostgreSQL.

O procedimento precisa estar documentado e ser repetível.

**Entrega:** rotina de backup, procedimento de restauração e evidência do teste.

---

## M3 — Sincronização manual com Open Finance

**Objetivo:** integrar os dados bancários ao Financial OS sem comprometer o ledger.

Esta é a fase tecnicamente mais importante do projeto.

### Sprint 1 — Arquitetura e adaptador

- Registrar ADR-001 com a decisão sobre o provedor.
- Criar interfaces de integração independentes da Pluggy.
- Implementar o adaptador do provedor escolhido.
- Modelar instituições, conexões e itens.
- Gerenciar credenciais e tokens com segurança.
- Definir o modelo de sincronização incremental.
- Mapear contas externas para `FinancialAccount`.

### Sprint 2 — Identidade e idempotência

- Persistir identificadores externos.
- Registrar a origem como `PLUGGY`.
- Impedir duplicidades entre sincronizações.
- Detectar movimentações já importadas por CSV ou OFX.
- Tratar transações que aparecem em mais de uma origem.
- Tratar a transição de `PENDING` para `POSTED`.
- Evitar duplicação quando uma transação muda de estado.
- Preservar referências externas e internas.

### Sprint 3 — Tratamento contábil

- Mapear créditos e débitos corretamente.
- Impedir que parcelas futuras entrem no saldo atual.
- Distinguir pagamento de fatura de estorno.
- Reconhecer reembolsos e estornos.
- Preservar a regra de compra de cartão como despesa única.
- Garantir que transferências próprias não sejam classificadas como receita ou despesa.
- Validar cada tipo de movimentação antes de gravar no ledger.

### Sprint 4 — Auditoria e conflitos

Implementar uma política explícita de atualização:

| Situação | Comportamento esperado |
|---|---|
| Nova movimentação | Importar |
| Movimentação já conhecida e sem edição manual | Atualizar campos permitidos |
| Movimentação corrigida manualmente | Preservar correção |
| Banco altera movimentação corrigida manualmente | Criar conflito para revisão |
| Banco remove movimentação | Registrar evento de remoção e preservar histórico |
| Pendente vira efetivada | Atualizar estado sem duplicar |

Criar registro de execução de sincronização, como `SyncRun`, contendo:

- Identificador da execução.
- Provedor e conexão.
- Início e término.
- Status.
- Quantidade de registros recebidos.
- Quantidade de registros novos.
- Quantidade de atualizações.
- Quantidade de conflitos.
- Erros sem dados sensíveis.

### Sprint 5 — Snapshots de saldo

- Armazenar o saldo informado pela instituição.
- Registrar a data e hora do snapshot.
- Separar saldo disponível de saldo contábil, quando fornecidos.
- Comparar o saldo bancário com o saldo calculado no Financial OS.
- Identificar diferenças.
- Apresentar possíveis explicações.
- Nunca criar ajustes automáticos no ledger.

**Critério de saída de M3**

- Os três bancos sincronizados.
- Duas execuções consecutivas sem duplicidades.
- Contas corretamente mapeadas.
- Transações pendentes e efetivadas tratadas corretamente.
- Correções manuais preservadas.
- Conflitos auditados.
- Saldos bancários comparados e diferenças explicadas.
- Dados conferidos com os extratos oficiais.

**Entrega:** sincronização manual funcional, com histórico e relatório de conciliação.

---

## M4 — Interface única

**Objetivo:** permitir o uso diário do Financial OS sem precisar chamar a API manualmente.

A interface será desenvolvida depois de a sincronização manual estar validada.

### Sprint 1 — Fundação do frontend

- React + TypeScript + Vite.
- Estrutura de navegação.
- Design system.
- Componentes reutilizáveis.
- Login e gerenciamento de sessão.
- Integração com a API.
- Tratamento de erros e estados de carregamento.
- Layout responsivo.

### Sprint 2 — Dashboard

- Saldo por instituição e conta.
- Saldo bancário e saldo calculado.
- Gastos do mês.
- Receitas do mês.
- Evolução mensal.
- Fluxo de caixa.
- Despesas por categoria.
- Últimas movimentações.
- Faturas e compromissos.
- Data da última sincronização.

### Sprint 3 — Revisão e operação

- Fila de transações pendentes de revisão.
- Fila de conflitos.
- Identificação de movimentações importadas.
- Visualização da origem dos dados.
- Histórico de sincronizações.
- Comparação de saldos.
- Correções manuais.
- Confirmação de sugestões de conciliação.

### Sprint 4 — Gestão financeira

- Cadastro e edição de contas.
- Categorias.
- Movimentações.
- Transferências.
- Cartões e faturas.
- Busca e filtros.
- Detalhamento de transações.

### Sprint 5 — Importação visual

- Upload de CSV e OFX.
- Preview.
- Seleção de perfil.
- Detecção de duplicidades.
- Confirmação de importação.
- Histórico de importações.
- Conciliação visual.

**Critério de saída de M4**

O sistema deve permitir consulta e operação diária pela interface, incluindo visualização de saldos, movimentações, faturas, sincronizações e pendências.

---

## M5 — Rotina automática

**Objetivo:** fazer o Financial OS permanecer atualizado sem intervenção diária.

### Atividades

- Agendamento de sincronização uma vez por dia.
- Recuperação de sincronizações perdidas quando o computador ficar desligado.
- Retentativas com controle de falhas.
- Idempotência em todas as execuções.
- Monitoramento por instituição.
- Avisos de falha.
- Avisos de consentimento próximo do vencimento.
- Registro de duração e resultado das execuções.
- Histórico de última sincronização bem-sucedida.

### Requisitos operacionais

- Não executar sincronizações concorrentes indevidas para a mesma conexão.
- Não perder o controle de paginação e checkpoints.
- Não marcar sincronização como concluída quando houver páginas pendentes.
- Não repetir operações financeiras de forma que gerem duplicidade.
- Permitir recuperação após falha parcial.

**Critério de saída de M5**

Uma semana de sincronização diária sem intervenção manual, com recuperação de falhas e dados consistentes.

---

## M6 — Categorização inteligente

**Objetivo:** reduzir o trabalho manual de classificar movimentações.

### Atividades

- Criar regras por descrição.
- Criar regras por estabelecimento.
- Criar regras por conta e tipo de movimentação.
- Definir prioridade e precedência das regras.
- Permitir que uma correção manual seja transformada em regra.
- Aplicar regras a novas transações.
- Permitir revisão das classificações automáticas.
- Auditar alterações de categoria.

### Critério de saída de M6

A quantidade de transações sem categoria deve ser pequena o suficiente para revisão em lote.

As regras devem ser previsíveis, explicáveis e reversíveis.

---

# 5. Evoluções futuras

Depois de completar M1 a M6, utilizar o sistema por aproximadamente dois meses antes de decidir quais funcionalidades realmente fazem falta.

As próximas entregas serão priorizadas pelo uso real.

### Planejamento financeiro
- Orçamento por categoria.
- Limites mensais.
- Recorrências.
- Assinaturas.
- Contas a pagar e receber.
- Previsão de fluxo de caixa.
- Metas financeiras.
- Reserva de emergência.

### Investimentos e patrimônio
- Renda fixa.
- Ações e ETFs.
- Fundos.
- Criptomoedas.
- Preço médio.
- Histórico de operações.
- Proventos.
- Patrimônio consolidado.
- Evolução patrimonial.
- Rentabilidade.

### Inteligência financeira
- Padrões de consumo.
- Despesas incomuns.
- Comparações mensais.
- Taxa de poupança.
- Insights financeiros.
- Consultas em linguagem natural.
- Assistente financeiro.

A IA, caso implementada, deverá utilizar consultas determinísticas como fonte dos números. Ela poderá explicar e interpretar, mas não inventar saldos nem alterar movimentações diretamente.

---

# 6. Decisões arquiteturais

Decisões relevantes devem ser registradas em Architecture Decision Records (ADRs).

### ADR-001 — Estratégia de acesso ao Open Finance

Avaliar:
- Meu Pluggy para uso pessoal.
- Limites de conexões e funcionalidades.
- Restrições de uso e termos vigentes.
- Alternativas pagas, caso o escopo mude.

A escolha deve ser documentada antes da implementação do conector.

### ADR-002 — Modelo de sincronização

Definir:
- Identidade externa.
- Idempotência.
- Atualização incremental.
- Transições de status.
- Checkpoints.
- Tratamento de exclusões.
- Conflitos com alterações manuais.

### ADR-003 — Estratégia de backup

Definir:
- Frequência.
- Retenção.
- Criptografia.
- Local de armazenamento.
- Recuperação.
- Testes periódicos.

### ADR-004 — Execução agendada

Definir:
- Responsável pelo agendamento.
- Recuperação após indisponibilidade.
- Concorrência.
- Retentativas.
- Monitoramento.

---

# 7. Fora do escopo atual

Para proteger o foco do projeto, ficam adiados:

- Multiusuário além da estrutura já existente.
- Câmbio e consolidação de moedas.
- Assistente com IA.
- Microsserviços.
- Kafka e Redis sem necessidade comprovada.
- Deploy em nuvem.
- Testes de carga.
- Comercialização do produto.

Esses itens só serão reconsiderados quando houver uma necessidade concreta.

---

# 8. Definition of Done

Uma entrega só será considerada concluída quando:

- [ ] Implementação concluída.
- [ ] Testes automatizados aprovados.
- [ ] Isolamento por household validado.
- [ ] Regras financeiras preservadas.
- [ ] Idempotência validada, quando aplicável.
- [ ] Auditoria implementada, quando aplicável.
- [ ] Segurança e proteção de dados verificadas.
- [ ] Migrações aditivas e revisadas.
- [ ] Documentação atualizada.
- [ ] README atualizado quando houver mudança de execução, configuração ou arquitetura.
- [ ] Nenhum segredo ou dado bancário sensível no Git.
- [ ] Pull Request revisado.
- [ ] Critérios de saída do marco comprovados.

**Regra especial:** entregas que dependem de dados bancários reais só podem ser consideradas concluídas depois da validação com os extratos e informações correspondentes. Testes simulados, sozinhos, não comprovam o critério de saída.

---

# 9. Prioridade executiva

| Prioridade | Entrega | Dependência |
|---|---|---|
| P0 | M1 — Validação dos dados | Nenhuma |
| P0 | M2 — Backup e restauração | Nenhuma |
| P1 | M3 — Sincronização manual | M1 e M2 |
| P1 | M4 — Interface única | M3 |
| P2 | M5 — Rotina automática | M3 e M4 |
| P2 | M6 — Categorização | M3 |
| P3 | Planejamento financeiro | Uso real do sistema |
| P3 | Investimentos e patrimônio | Uso real do sistema |
| P3 | Inteligência financeira | Dados consolidados |

---

# 10. Critério de sucesso do projeto

O Financial OS terá atingido seu objetivo principal quando:

1. Nubank, Mercado Pago e Itaú estiverem conectados.
2. As contas e transações forem sincronizadas corretamente.
3. Nenhuma sincronização duplicar movimentações.
4. Correções manuais forem preservadas.
5. Conflitos forem identificados e auditados.
6. Os saldos bancários forem comparáveis aos saldos calculados.
7. O dashboard apresentar os dados atualizados.
8. A sincronização diária funcionar sem intervenção.
9. O usuário conseguir revisar exceções em uma única interface.
10. CSV e OFX continuarem disponíveis como alternativas.

**Direção do produto:**

**Validar → Proteger → Sincronizar → Visualizar → Automatizar → Aprimorar**

**Próximo marco oficial: M1 — Validar os dados bancários do Nubank, Mercado Pago e Itaú usando o Meu Pluggy, sem alterar o Financial Core.**
