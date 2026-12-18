# ADR-09: Classificação ACMG por pontos, sempre como sugestão

## Decisão

A classificação usa o modelo de pontos de Tavtigian (Supporting ±1, Moderate ±2, Strong ±4, Very Strong ±8): Patogênica ≥ 10, Provavelmente patogênica 6 a 9, VUS 0 a 5, Provavelmente benigna −1 a −6, Benigna ≤ −7. O resultado é sempre rotulado como "classe sugerida, requer curadoria". Os critérios e limiares ficam em YAML.

## Alternativas

- Regras combinatórias da ACMG 2015 em código.
- Não classificar.

## Justificativa

O modelo de pontos é aditivo, explicável e configurável. A ferramenta não substitui a curadoria humana, por isso a classe é sempre sugerida.

## Consequências

- Motor em M5-T02; frequência BA1 ≥ 0,05, BS1 ≥ 0,01 e PM2 Supporting (M5-T03).
- PP3/BP4 com um preditor por variante; limiares de REVEL e AlphaMissense não conferidos na fonte original (H-3); REVEL ≤ 0,003 conta como BP4 Very Strong (M5-T04).
- PVS1 simplificado: último exon fica SUGGESTED, sem pontos, em vez de +4 do R-14 (M5-T05). PS1 sempre NOT_EVALUATED.
- Filtros duros e pesos em `default.yaml` lidos com snakeyaml 2.3 (SafeConstructor) (M5-T01).

## Estado

Aceita.
