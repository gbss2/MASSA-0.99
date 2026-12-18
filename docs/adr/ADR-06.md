# ADR-06: Três camadas de dados atrás de `AnnotationSource`

## Decisão

Cada fonte de anotação implementa `AnnotationSource` e pode vir de três camadas: L1 arquivo local (VCF/TSV com tabix), L2 cache persistente no DuckDB e L3 API remota. O pipeline não sabe de qual camada veio o dado.

## Alternativas

- Consultar APIs sempre, sem cache.
- Exigir todas as bases locais.

## Justificativa

Arquivos locais dão reprodutibilidade e privacidade; APIs dão cobertura sem baixar dezenas de GB; o cache evita repetir chamadas e respeita limites de taxa.

## Consequências

- `AnnotationValue` com estado (PRESENT, ABSENT, NOT_QUERIED, ERROR) (M1-T04); contrato em M1-T05.
- `HttpGateway` com resilience4j 2.2.0: limite de taxa, retry 1 s ×2 com jitter 0,5, Retry-After limitado a 120 s, circuito abre após 5 falhas por 60 s; 4xx não conta como falha do circuito (M2-T01).
- O `HttpGateway` usa HTTP/1.1: o rest.ensembl.org respondia "Broken pipe" ao cliente HTTP/2 do Java (M8-T01a).
- TTL do cache de API: 30 dias (M2-T03).
- Fontes derivadas (HGNC, ClinGen, OMIM, GWAS, ClinPGx) não entram no cache de variantes (M4-T07).
- MyVariant.info em lotes de até 1000 ids HGVS; CADD lido do campo `dbnsfp.cadd.phred` (REGRA7).
- ClinPGx consultado por gene em `/v1/data/clinicalAnnotation?location.genes.symbol=<G>&view=base`; a rota com `relatedGenes` respondia 400 (M4-T08).

## Estado

Aceita.
