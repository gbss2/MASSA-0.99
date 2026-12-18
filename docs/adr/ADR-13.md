# ADR-13: Formatos de entrada da v1

## Decisão

A v1 lê VCF, VCF.gz, BCF, gVCF, BED, TSV (chrom, pos, ref, alt) e listas de rsID. Ficam fora: MAF, GFF3/GTF e HGVS livre.

## Alternativas

- Aceitar todos os formatos comuns desde a v1.

## Justificativa

Cobre a entrada de quase todos os fluxos de sequenciamento; os demais formatos exigem regras de conversão próprias e podem vir depois.

## Consequências

- Leitores em M3-T01 a M3-T04 (htsjdk 4.3.0); saídas VCF, TSV, JSONL, Parquet e HTML em M3-T05 a M3-T08.
- Blocos de referência do gVCF são ignorados (M3-T02).

## Estado

Aceita.
