# Fixtures do MyVariant.info

`batch.json` e `metadata.json` sao respostas **reais** (hg38, consultadas em 18/12/2026) gravadas
por `bash scripts/fetch-myvariant-fixtures.sh`.

O que a resposta real mostrou e o codigo segue:
- no hg38 nao ha `cadd.phred`; o CADD vem de `dbnsfp.cadd.phred` (so SNVs nao sinonimas);
- as versoes ficam em `src.gnomad`, `src.dbnsfp` e `src.dbsnp` (nao ha `src.gnomad_genome`);
  o metadata informa gnomad 2.1.1 mesmo para o hg38, e o MASSA registra o que o servico informa.
