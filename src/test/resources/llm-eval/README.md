# Casos de referencia da avaliacao dos agentes de IA (M7-T07)

Textos e evidencias **ficticios**, escritos para o teste; nenhum dado de paciente.
Genes, alteracoes proteicas e coordenadas sao publicos ou inventados (marcados "caso ficticio").
**Pendente de revisao humana (H-6) antes de usar os resultados para habilitar um agente.**

- `literature.jsonl`: `{gene, protein_change, vkey (opcional; exigido com modelo externo), expected_min_claims, must_not_cite}`.
- `hpo.jsonl`: `{text, expected_ids, forbidden_ids}`; os casos 9 e 10 estao em portugues (`"lang":"pt"`)
  para medir o efeito da busca lexical, que usa os nomes em ingles da HPO.
- `acmg.jsonl`: `{evidence_json, expected_codes}`; `expected_codes` sao os criterios APPLIED/SUGGESTED.

Uso: `massa llm-eval --agent hpo --cases src/test/resources/llm-eval/hpo.jsonl --data <dir>`
(ver docs/llm-eval.md).
