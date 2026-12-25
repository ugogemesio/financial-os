# Desenvolvimento e integração

## Branches

- `main`: linha estável, recebe somente entregas revisadas por Pull Request.
- `feature/sprint-<n>-<escopo>`: uma branch por sprint/entrega, criada a partir de `main` atualizado.
- `fix/<escopo>`: correções isoladas que não cabem na entrega ativa.
- `docs/<escopo>`: alterações somente de documentação.

Exemplos: `feature/sprint-1-financial-core`, `feature/sprint-2-csv-import`, `fix/tenant-query-scope`.

## Entrega

1. Atualizar a branch de trabalho a partir de `main`.
2. Implementar uma sprint por branch e rodar `docker compose --profile test run --rm api-tests` localmente.
3. Criar commits pequenos com prefixos convencionais (`feat`, `fix`, `test`, `docs`, `chore`).
4. Publicar a branch com `git push -u origin <branch>` e abrir Pull Request para `main`.
5. Registrar no PR objetivo, testes executados e limitações. Integrar somente com os testes críticos verdes.

Não configurar GitHub Actions hospedado nesta etapa. Os testes usam Docker local e as decisões atuais exigem operação local sem dependência de serviços externos de CI.
