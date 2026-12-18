# ADR-12: Segredos só por variáveis de ambiente

## Decisão

Chaves e senhas são lidas apenas de variáveis de ambiente: `MASSA_NCBI_API_KEY`, `MASSA_OMIM_API_KEY`, `MASSA_LLM_API_KEY`. Nada de segredo no código, na configuração versionada ou em `.env` versionado.

## Alternativas

- Arquivo de configuração com as chaves.
- Cofre de segredos externo.

## Justificativa

A 0.99 tinha chaves no código (achado crítico da auditoria). Variáveis de ambiente são o mínimo comum a todos os ambientes.

## Consequências

- Segredos removidos do código (M0-T01). A revogação das chaves antigas é passo humano e segue pendente (H-1).
- O checklist de release confere que nenhum valor de `MASSA_*` está no repositório.

## Estado

Aceita.
