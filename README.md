# Financial OS

Plataforma de inteligência financeira pessoal, com arquitetura modular, isolamento por household e importação/integradores desacoplados. O início será local e sem serviços pagos; acesso Open Finance real depende de validar o caminho de produção.

## Estado atual

Sprints 1–4 concluídas: Financial Core, importação CSV/OFX, reconciliação e Dashboard API. O PR #5 corrigiu compromissos vencidos e estabilidade de paginação. O projeto continua local, com Java 21, Spring Boot 3.4, PostgreSQL e Flyway. O M1 de validação dos dados Pluggy não está concluído; ainda não existe integração Pluggy com o Financial Core nem frontend.

## Executar

Requer Docker Compose. Para executar testes ou aplicação diretamente no host, também é necessário Java 21.

```bash
docker compose up --build
```

A API ficará em `http://localhost:18080`; o endpoint de saúde fica em `http://localhost:18080/actuator/health`. O banco usa o volume local `financial_os_pg` e publica a porta local 55432. Cadastro, login e logout ficam em `/api/auth/register`, `/api/auth/login` e `/api/auth/logout`; operações mutáveis exigem token CSRF de `/api/auth/csrf` no header `X-CSRF-TOKEN`.

Financial Core está disponível em `/api/households/{householdId}/accounts`, `/categories`, `/merchants` e `/transactions`. Transações permitem criar postings multi-conta; resumo de despesa líquida fica em `/transactions/summary`. Alterações manuais de categoria, merchant e valor têm histórico em `/transactions/{transactionId}/audit`.

Importação CSV local: crie um perfil em `/api/households/{householdId}/import-profiles`, envie o arquivo para `/api/households/{householdId}/imports/csv/preview?accountId=...&profileId=...`, revise a amostra e erros, depois use `POST /imports/{batchId}/confirm` ou `POST /imports/{batchId}/cancel`. Um preview não cria transações. Registros confirmados aparecem em `GET /api/households/{householdId}/transactions`. O upload tem limite de 5 MB e 10.000 linhas; aceite UTF-8. O perfil configura delimitador, separador decimal/de milhar, padrão de data, convenção de sinais e nomes de cabeçalhos. Solicitações mutáveis exigem sessão autenticada e CSRF.

Para executar testes automatizados sem instalar Java no host, use `docker compose --profile test run --rm api-tests`. O perfil inicia um PostgreSQL isolado na porta local 55433 e guarda o cache Maven em volume separado.

## Documentação

- [Roadmap](ROADMAP.md)
- [Arquitetura](ARCHITECTURE.md)
- [Modelo de domínio](DOMAIN_MODEL.md)
- [Plano de implementação](IMPLEMENTATION_PLAN.md)
- [Segurança e privacidade](SECURITY.md)
