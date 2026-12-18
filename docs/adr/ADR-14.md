# ADR-14: Orquestração das fontes por regra, não por modelo de linguagem

## Decisão

Quais fontes consultar e em que ordem é decidido por regras fixas no código e na configuração, nunca por um modelo de linguagem.

## Alternativas

- Deixar um agente de modelo de linguagem escolher as fontes.

## Justificativa

Regras fixas são reprodutíveis, auditáveis e não dependem de rede ou de modelo.

## Consequências

- Fontes padrão: clinvar, alphamissense, revel, gnomad, hgnc, clingen, só as instaladas; as demais avisam e ficam NOT_QUERIED; `--sources` explícito não instalado sai com código 3 (M6-T01).
- Os agentes de modelo de linguagem (M7) têm fluxo fixo e só redigem texto sobre dados já obtidos.

## Estado

Aceita.
