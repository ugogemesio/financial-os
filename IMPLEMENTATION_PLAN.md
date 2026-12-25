# Plano de implementação

## Diagnóstico

Diretório de trabalho estava vazio, sem código ou instruções locais. Ambiente tem Node 24 e Docker 29, mas Java 17 e não tem Maven/Gradle. Projeto vai exigir Java 21; wrapper Maven será incluído para dispensar instalação global. A primeira entrega cria fundação executável em ambiente Java 21, mas não é possível validá-la neste ambiente com Java 17.

## Backlog priorizado

1. Fundação: Maven Wrapper, Spring Boot, configuração por ambiente, Compose/PostgreSQL, Flyway e health check.
2. Identidade e tenancy: usuários, households, membership, autenticação, autorização por household e testes de isolamento.
3. Ledger: contas, conexões abstratas, transações idempotentes e trilha de auditoria.
4. Importação: OFX/CSV, normalização, duplicidade e classificação manual.
5. Inteligência determinística: recorrências, parcelas e fluxo projetado separado do realizado.
6. Web: shell React responsivo e dashboard consumindo API real.
7. Open Finance: matriz de cobertura/preço/termos, sandbox e adaptador escolhido após avaliação comercial.
8. SaaS: billing e operação multi-tenant após validação de uso e requisitos.

## Complexidade (estimativa relativa)

Fundação: baixa (1 sprint). Identidade e isolamento: média/alta (1–2 sprints). Importação robusta: alta (2–3). Integração Open Finance: alta e dependente de contratos/cobertura (2–4 por fornecedor). Inteligência inicial: média (2). SaaS e segurança operacional: alta (contínua).

## Restrição de custo e estratégia Open Finance

Requisito inicial: execução local e sem serviços pagos. PostgreSQL roda via Docker Compose na máquina do usuário; sem cloud, Redis, LLM hospedado, billing ou observabilidade SaaS. Para Open Finance, primeiro avaliar sandbox gratuito e se existe um caminho de acesso real sem custo. Não colocar Pluggy ou Belvo como dependências do MVP sem aprovação explícita de custo.

Limite importante: Open Finance real não é uma API pública anônima para qualquer aplicativo. O Banco Central descreve participação por instituições autorizadas e sujeitas a requisitos; o ecossistema exige testes e certificação para participantes. Portanto, "local e sem custo" é compatível com desenvolvimento/sandbox, mas não garante conexão real de produção. Antes da implementação do conector real, verificar se o usuário pode operar por instituição participante/parceria sem custo recorrente ou se essa meta exige mudar o escopo. Não fazer scraping nem coletar senha bancária.

## Riscos e decisões pendentes

- Java 21 precisa estar disponível no ambiente de execução/CI.
- Acesso a dados reais de Open Finance pode depender de instituição participante, autorização, certificação ou parceiro; sandbox gratuito não implica produção gratuita.
- Provider coverage e condições para Itaú, Nubank e Mercado Pago variam por produto e tipo de conexão; não assumir cobertura uniforme.
- Household familiar requer papéis, consentimento e visibilidade por membro explicitamente definidos.
- Retenção, exclusão, exportação e base legal LGPD precisam de decisão de produto/jurídica antes de produção.
- CSV/OFX têm formatos e identificadores inconsistentes; deduplicação por hash pode gerar falso positivo.
- Open Finance possui expiração/renovação de consentimento e indisponibilidade externa.
- Previsões e recorrências precisam mostrar confiança e separar estimativa de fato.

## Sprint 1

- Entregar estrutura Maven/Spring Boot 3.x em Java 21, configuração local e Docker Compose PostgreSQL, sem dependências pagas.
- Adicionar Flyway para identidade, household, membership e auditoria.
- Implementar registro/login/logout por sessão HTTP, BCrypt, CSRF, membership e health check.
- Criar testes automatizados de health, registro, login, senha incorreta, duplicidade e isolamento entre households.
- Critério de aceite: iniciar aplicação e bancos via Compose, migration aplicada, testes passando, nenhum segredo versionado e nenhuma chamada a serviço pago.

## Estado da fundação (atualizado)

Implementados os arquivos de aplicação, entidades `User`, `Household` e `HouseholdMember`, migrações, autenticação por sessão local, CSRF, listagem/leitura limitada aos households associados, Compose com banco de teste isolado e testes de integração. Java 21 não está instalado no host (Ubuntu 26.04), mas build, execução e testes foram validados em contêiner local Java 21. Os 5 testes de integração passaram.
