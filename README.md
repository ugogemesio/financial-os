# Financial OS

Plataforma de inteligência financeira pessoal, com arquitetura modular, isolamento por household e importação/integradores desacoplados. O início será local e sem serviços pagos; acesso Open Finance real depende de validar o caminho de produção.

## Estado atual

Fundação Fase 1: Spring Boot 3.4, Java 21, PostgreSQL, Flyway, autenticação local e testes de integração. O host tem Java 17, mas Docker executa build e aplicação com Java 21; não é necessário instalar Java para o fluxo via Compose.

## Executar

Requer Docker Compose. Para executar testes ou aplicação diretamente no host, também é necessário Java 21.

```bash
docker compose up --build
```

A API ficará em `http://localhost:18080`; o endpoint de saúde fica em `http://localhost:18080/actuator/health`. O banco usa o volume local `financial_os_pg` e publica a porta local 55432. Cadastro, login e logout ficam em `/api/auth/register`, `/api/auth/login` e `/api/auth/logout`; operações mutáveis exigem token CSRF de `/api/auth/csrf` no header `X-CSRF-TOKEN`.

Financial Core está disponível em `/api/households/{householdId}/accounts`, `/categories`, `/merchants` e `/transactions`. Transações permitem criar postings multi-conta; resumo de despesa líquida fica em `/transactions/summary`. Alterações manuais de categoria, merchant e valor têm histórico em `/transactions/{transactionId}/audit`.

Para executar testes automatizados sem instalar Java no host, use `docker compose --profile test run --rm api-tests`. O perfil inicia um PostgreSQL isolado na porta local 55433 e guarda o cache Maven em volume separado.

## Documentação

- [Arquitetura](ARCHITECTURE.md)
- [Modelo de domínio](DOMAIN_MODEL.md)
- [Plano de implementação](IMPLEMENTATION_PLAN.md)
- [Segurança e privacidade](SECURITY.md)
