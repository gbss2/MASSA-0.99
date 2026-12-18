# ADR-10: Enriquecimento ORA local; g:Profiler opcional

## Decisão

O enriquecimento é feito localmente por ORA (teste hipergeométrico com correção de Benjamini-Hochberg, commons-math3), com coleções GMT e universo explícito. O g:Profiler é opcional e exige `--allow-online`.

## Alternativas

- Manter o BioEnrichment da 0.99.
- Usar só serviços remotos.

## Justificativa

ORA local é reprodutível e não envia a lista de genes para fora. O BioEnrichment dependia de serviços e código legados.

## Consequências

- BioEnrichment removido.
- No g:Profiler o campo do universo é `background`; `custom_bg` foi recusado pela API (REGRA7).
- O p corrigido do g:Profiler é gravado em p e q (M5-T11).

## Estado

Aceita.
