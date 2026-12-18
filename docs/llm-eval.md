# Avaliacao offline dos agentes de IA

Gerado por `massa llm-eval`. Cada secao abaixo e uma execucao manual com os casos ficticios de
`src/test/resources/llm-eval/`. Criterio de uso: um agente so e habilitado na interface se a fracao
de respostas aceitas for >= 0,9 e, para HPO, a precisao for >= 0,8.

## Como rodar

Com um modelo configurado no bloco `llm` do YAML (`enabled: true`, `base_url`, `model`):

```
massa llm-eval --agent acmg --cases src/test/resources/llm-eval/acmg.jsonl --config massa.yaml
massa llm-eval --agent hpo --cases src/test/resources/llm-eval/hpo.jsonl --config massa.yaml --data <dir-de-dados>
massa llm-eval --agent literature --cases src/test/resources/llm-eval/literature.jsonl --config massa.yaml --allow-online
```

- `hpo` so roda com modelo local (texto clinico nao sai da maquina) e precisa da ontologia
  instalada (`massa data download hpo`).
- `literature` consulta o Europe PMC e o PubMed com o gene e a alteracao de cada caso (dados publicos).
  Com modelo externo, cada caso precisa de `vkey`.
- Cada caso roda duas vezes: a primeira rodada da as metricas, a segunda mede o determinismo.
- As chamadas ficam registradas em `llm-eval-audit.duckdb` (opcao `--audit-db`).

Metricas: fracao de respostas aceitas pelos validadores; HPO: precisao e revocacao contra
`expected_ids` e termos proibidos propostos; literatura: fracao de afirmacoes com PMID verificado e
casos com o minimo de afirmacoes; ACMG: fracao de casos com todos os `expected_codes` justificados;
latencia mediana e p95; tokens de entrada e saida; fracao de respostas identicas na segunda rodada.

Os casos ainda precisam de revisao humana (pendencia H-6) antes de os resultados servirem para
habilitar um agente.

## Execucoes

Nenhuma execucao registrada ainda: o ambiente em que o M7 foi feito nao tinha modelo configurado.
