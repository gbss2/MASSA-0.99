# ADR-03: Chave canônica de variante `build:contig:pos:ref:alt`

## Decisão

Toda variante é identificada pela chave `build:contig:pos:ref:alt`: posição 1-based, contig sem prefixo `chr`, mitocôndria como `MT`, alelos aparados e alinhados à esquerda contra o FASTA de referência, multialélicos divididos em uma variante por alelo. A conversão para SPDI é explícita (`Spdi`).

## Alternativas

- Usar o rsID como chave.
- Usar HGVS g.
- Usar GA4GH VRS.

## Justificativa

O rsID não identifica o alelo e muda entre versões do dbSNP; HGVS tem várias grafias para a mesma variante; VRS exige uma biblioteca e serialização que não existem em Java estável. A chave textual é legível, ordenável e serve de chave no DuckDB.

## Consequências

- `VariantKey`, `Contigs`, `VariantNormalizer` (M1-T02, M1-T03).
- rsIDs são resolvidos em variantes pelo NCBI Variation Services (M1-T07).
- Toda fonte recebe a chave já normalizada; o cache usa a mesma chave.

## Estado

Aceita.
