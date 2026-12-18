# ADR-11: Modelos de linguagem atrás de interface própria, desligados por padrão

## Decisão

Qualquer uso de modelo de linguagem passa por `LlmClient`. O bloco `llm` vem desligado por padrão e há opção de modelo local (R-20).

## Alternativas

- Integrar um fornecedor específico diretamente.
- Não usar modelos de linguagem.

## Justificativa

Isola o fornecedor, permite modelo local por privacidade e mantém a ferramenta útil sem nenhum modelo.

## Consequências

- `OpenAiCompatibleClient` (POST `<base>/chat/completions`, temperatura 0, http só para 127.0.0.1/localhost), `max_tokens` 1024, chave em `api_key_env: MASSA_LLM_API_KEY` (M7-T01).
- `PayloadGuard` é o único criador de pedidos externos e bloqueia dados identificáveis (M7-T02).
- A curadoria de HPO por texto livre e o comentário do QC só aceitam modelo local (M7-T04, M7-T06).
- Avaliação offline em `massa llm-eval`; nenhuma rodada com modelo real foi feita (M7-T07).

## Estado

Aceita.
