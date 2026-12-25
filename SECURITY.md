# Segurança e privacidade

## Princípios

Minimização de dados, isolamento por household, menor privilégio, consentimento explícito para integrações e trilha de auditoria. Não coletar credenciais bancárias nem fazer scraping. Tokens de provedores são segredos e devem ser cifrados em repouso com chave fora do banco; em cloud usar KMS/secret manager. Nunca registrar tokens, senhas, descrições financeiras ou payloads integrais em logs.

## Controles de implementação

- Na execução local inicial, Spring Security usa sessão HTTP no servidor e cookie `HttpOnly`; sem token persistido em `localStorage`. CSRF usa token mantido na sessão e header `X-CSRF-TOKEN` em operações mutáveis. Reiniciar a API encerra sessões.
- Senhas são codificadas com BCrypt (cost 12); não há recuperação por e-mail nesta fase local.
- Verificar associação e papel do usuário no servidor em cada caso de uso.
- Consultas financeiras sempre limitadas ao household autorizado; testes automatizados devem tentar acesso cruzado.
- Financial Core usa `household_id` em tabelas de domínio e chaves estrangeiras compostas para impedir associação entre household e conta/categoria/merchant de outro escopo.
- Descrição original e valor original da transação não são alterados por correções. Categoria, merchant e valor efetivo editados manualmente geram auditoria com usuário e instante; auditoria guarda só identificadores e valores necessários.
- Uploads CSV/OFX têm limite local de 5 MB, são interpretados como dados não confiáveis e nunca executados. O parser valida encoding/estrutura/números/datas; preview não cria postings. Confirmações revalidam household, conta, duplicidade e estado sob transação/locks. Logs não recebem linhas, descrições, identificadores de conta bancária ou conteúdo bruto.
- Snapshots não alteram o ledger. Confirmação de transferência própria é explícita e registra alterações de status das transações substituídas com usuário e timestamp; os registros importados permanecem preservados.
- HTTPS/TLS em trânsito, criptografia de disco/backups e gestão/rotação de chaves em produção.
- Senhas com algoritmo apropriado (Argon2id ou BCrypt), política de sessão, proteção contra força bruta e recuperação segura.
- Validação de entrada, limites de tamanho, rate limit em endpoints sensíveis e CORS restrito.
- Auditoria de alterações relevantes sem cópia de dados financeiros sensíveis.
- Backups cifrados e restauração ensaiada; retenção e exclusão com propagação a derivados.
- Segredos por ambiente; `.env` local ignorado pelo Git. Dados sintéticos em desenvolvimento.

## LGPD e Open Finance

Definir controlador/operadores, finalidade, base legal, transparência, direitos de titulares, retenção e resposta a incidentes antes de produção. Registrar consentimento/escopo e estado de conexão quando aplicável; permitir revogação e desconexão. Não enviar dados financeiros a LLM sem avaliação de finalidade, retenção, região, contrato e consentimento; consultas do copiloto devem usar ferramentas autorizadas e agregações mínimas.

## Ameaças principais

Acesso cruzado entre households, vazamento por logs/backups, comprometimento de token, importação malformada, duplicação ou adulteração de transações e prompt injection via descrições de transação. Conteúdo bancário é dado não confiável e não pode instruir ferramentas do copiloto.
