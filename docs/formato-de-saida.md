# Formato de saída do MASSA

> Somente para pesquisa; não validado para uso diagnóstico.

Cada execução fica num banco DuckDB (`massa.duckdb`) e pode ser exportada em TSV, JSONL, VCF anotado,
Parquet e HTML (`annotate --format` ou `export --format`). Os arquivos se chamam `massa.<ext>` dentro de
`--out`. Todos carregam o mesmo manifesto da execução: versão do MASSA, build do genoma, `run_id` e, para
cada fonte usada, versão, data, modo de acesso (FILE ou API) e licença.

## Estado de cada valor

Todo campo de fonte tem um de quatro estados. A 0.99 escrevia a palavra `null` para todos os casos;
na 1.0 eles são distintos.

| Estado (JSONL e Parquet) | TSV e VCF | Significado |
|---|---|---|
| `PRESENT` | o valor | a fonte tem dado para a variante (ou para o gene) |
| `ABSENT` | `.` | a fonte foi consultada e não tem a variante |
| `NOT_QUERIED` | `NQ` | a fonte não foi consultada: não instalada, sem suporte ao build, fonte online sem `--allow-online`, ou fonte por gene sem gene definido |
| `ERROR` | `ERR` | a consulta falhou (rede, tempo esgotado, arquivo ilegível); a mensagem vai para o log da execução |

## Chave da variante (`vkey`)

`build:contig:pos:ref:alt`, por exemplo `GRCh38:1:230817770:G:A`. A posição é 1-based, o contig vem sem
`chr` (mitocôndria `MT`), os alelos estão em maiúsculas, normalizados (sem bases comuns nas pontas e
alinhados à esquerda) e cada ALT de um multialélico vira uma linha.

## TSV

```
#MASSA_version=<versao>
#MASSA_build=GRCh38
#MASSA_run=<run_id>
#MASSA_source=<fonte>|<versao>|<data>|<FILE ou API>|<licenca>      (uma linha por fonte)
# legenda: . = ausente na base; NQ = nao consultado; ERR = falha da fonte
vkey  chrom  pos  ref  alt  input_id  filter  qual  genotype  <fonte>.<campo> ...
...
# nota: <aviso de licenca>                                         (so quando alguma fonte exige)
```

| Coluna | Tipo | Conteúdo |
|---|---|---|
| `vkey` | texto | chave canônica |
| `chrom`, `pos`, `ref`, `alt` | texto, inteiro, texto, texto | a variante normalizada |
| `input_id` | texto | ID da entrada (coluna ID do VCF, `id` do TSV ou o rsID); `.` se não houver |
| `filter`, `qual` | texto, número | FILTER e QUAL do VCF de entrada |
| `genotype` | texto | genótipo da amostra escolhida em relação a este ALT (`0/1`, `1/1`, `./1`...) |
| `<fonte>.<campo>` | ver tabela de campos | uma coluna por campo de cada fonte usada, em ordem alfabética de fonte |

## JSONL

A primeira linha é o manifesto: `{"manifest": {"run_id", "massa_version", "genome_build", "input_path",
"input_sha256", "started_at", "finished_at", "status", "sources": [{"name", "version", "date",
"access_mode", "license"}]}}`. Cada linha seguinte é uma variante:

```
{"vkey": "...", "chrom": "1", "pos": 1, "ref": "G", "alt": "T",
 "input_id": "...", "filter": "PASS", "qual": 50.0, "genotype": "0/1",
 "annotations": {"<fonte>": {"<fonte>.<campo>": {"status": "PRESENT", "value": "..."}}},
 "acmg_draft": {...}}
```

`input_id`, `filter`, `qual` e `genotype` só aparecem quando existem. `value` só aparece com
`status = PRESENT`. `acmg_draft` só aparece quando um rascunho de justificativa ACMG foi revisado e
aprovado por uma pessoa (`status: REVISADO`, com `reviewer`, `reviewed_at` e, se houve edição,
`edited_text`).

## VCF anotado

`massa.vcf.gz` (bgzip, com índice `.tbi`). O cabeçalho repete o manifesto em linhas `##MASSA_*`. As colunas
CHROM, POS, REF e ALT trazem a variante normalizada, uma linha por ALT; ID e FILTER saem vazios (`.`) e os
valores de entrada vão para o INFO:

| INFO | Conteúdo |
|---|---|
| `MASSA_KEY` | chave canônica |
| `MASSA_ID` | ID da entrada |
| `MASSA_GT` | genótipo em relação a este ALT |
| `MASSA_FILTER_IN` | FILTER da entrada |
| `MASSA_<FONTE>_<CAMPO>` | um campo de fonte, em maiúsculas, com `.` trocado por `_` (ex.: `hgnc.id` → `MASSA_HGNC_ID`, `vep.most_severe` → `MASSA_VEP_MOST_SEVERE`) |

Nos valores, `;`, `=`, `,` e `%` viram `%3B`, `%3D`, `%2C` e `%25`; espaços e quebras de linha viram `_`.

## Parquet

`massa.parquet` em formato longo, uma linha por variante, fonte e campo: `vkey, chrom, pos, ref, alt,
input_id, source_name, field, status, value`. O manifesto vai ao lado, em `massa.parquet.manifest.json`.

## HTML

`massa.html` é um relatório estático, sem nenhum recurso externo, com o aviso de uso em pesquisa, os dados
da execução, a tabela de fontes (nome, versão, data, modo, licença), os contadores de falha por fonte e a
tabela de variantes com as mesmas colunas do TSV, ordenável e filtrável por coluna. Para execuções grandes
ele mostra só as primeiras linhas e avisa; o conjunto completo está no TSV, no Parquet ou no banco. A
priorização e o detalhe de cada variante (evidências, componentes do score) ficam na interface web
(`massa serve`).

## Campos por fonte

Fontes marcadas "por gene" usam o gene escolhido pelo VEP (`vep.gene` ou `vep.gene_id`); sem a fonte
`vep` na execução, os campos delas ficam `NQ`. Listas são separadas por `|` (nomes) ou `,` (códigos).

| Campo | Tipo | Conteúdo |
|---|---|---|
| `alphamissense.score` | número 0–1 | escore de patogenicidade do AlphaMissense (só missense; se houver vários transcritos, o maior) |
| `alphamissense.class` | texto | classe do AlphaMissense (`likely_benign`, `ambiguous`, `likely_pathogenic`) |
| `alphamissense.transcript` | texto | transcrito do escore |
| `alphamissense.protein_variant` | texto | troca de aminoácido (ex.: `R534L`) |
| `cadd.phred` | número | CADD v1.7, escala PHRED |
| `cadd.raw` | número | CADD v1.7, escore bruto |
| `clingen.best_validity` | texto | validade gene-doença mais forte (Definitive > Strong > Moderate > Limited...) — por gene |
| `clingen.moi` | lista | modos de herança das curadorias — por gene |
| `clingen.diseases` | lista | doenças das curadorias — por gene |
| `clingen.hi_score` | texto | escore de haploinsuficiência — por gene |
| `clinpgx.n_clinical_annotations` | inteiro | número de anotações clínicas de farmacogenética do gene — por gene, online |
| `clinpgx.best_level` | texto | melhor nível de evidência (1A, 1B, 2A, 2B, 3, 4) — por gene, online |
| `clinpgx.drugs` | lista | até 20 fármacos, do melhor nível para o pior — por gene, online |
| `clinpgx.url` | texto | página do gene no ClinPGx — por gene, online |
| `clinvar.clnsig` | texto | significância clínica (CLNSIG) |
| `clinvar.revstat` | texto | status de revisão (CLNREVSTAT) |
| `clinvar.stars` | inteiro 0–4 | estrelas derivadas do status de revisão |
| `clinvar.condition` | texto | condições (CLNDN) |
| `clinvar.allele_id` | inteiro | ALLELEID |
| `clinvar.gene` | texto | GENEINFO |
| `gnomad.af`, `gnomad.ac`, `gnomad.an`, `gnomad.nhomalt` | número, inteiro | frequência, contagem de alelos, alelos genotipados e homozigotos |
| `gnomad.af_grpmax`, `gnomad.grpmax` | número, texto | maior frequência entre grupos genéticos e o grupo |
| `gnomad.filter` | texto | FILTER do gnomAD (`PASS` ou os filtros) |
| `gnomad.covered` | `true` | a variante está no arquivo do gnomAD |
| `gwas.n_associations` | inteiro | associações do GWAS Catalog para o rsID (o locus, não necessariamente este alelo) |
| `gwas.traits` | lista | traços associados |
| `gwas.min_pvalue` | número | menor p-valor |
| `gwas.pmids` | lista | PMIDs dos estudos |
| `hgnc.id`, `hgnc.symbol`, `hgnc.name` | texto | identificador, símbolo e nome aprovados — por gene |
| `hgnc.locus_group` | texto | grupo do locus (ex.: `protein-coding gene`) — por gene |
| `hgnc.omim_id` | lista | MIM do gene — por gene |
| `myvariant.gnomad_genome_af`, `myvariant.gnomad_exome_af` | número | frequência no gnomAD (a versão vai no manifesto) — online |
| `myvariant.cadd_phred` | número | CADD PHRED (no GRCh38 vem do dbNSFP, só SNVs não sinônimas) — online |
| `myvariant.rsid` | texto | rsID do dbSNP — online |
| `omim.gene_mim` | texto | MIM do gene — por gene |
| `omim.phenotypes` | lista | fenótipos do genemap2 — por gene |
| `omim.inheritance` | lista | modos de herança — por gene |
| `revel.score` | número 0–1 | escore REVEL |
| `vep.most_severe` | texto | consequência mais grave entre todos os transcritos — online |
| `vep.transcript`, `vep.gene`, `vep.gene_id` | texto | transcrito de referência (MANE Select; senão o canônico com a consequência mais grave), símbolo e ID Ensembl do gene — online |
| `vep.consequence`, `vep.impact` | texto | consequência e impacto (HIGH, MODERATE, LOW, MODIFIER) no transcrito de referência — online |
| `vep.hgvsc`, `vep.hgvsp` | texto | HGVS c. e p. no transcrito de referência — online |
| `vep.amino_acids`, `vep.protein_pos` | texto, inteiro | troca de aminoácidos e posição na proteína — online |
| `vep.mane_select` | texto | RefSeq MANE Select, quando houver — online |
| `vep.all_transcripts_json` | JSON | todos os transcritos devolvidos pelo VEP — online |

## Colunas da 0.99

A 0.99 gravava `<lista>.annotated` com 17 colunas. A auditoria (achado F-02) mostrou que várias tinham
conteúdo diferente do nome do cabeçalho; a coluna "conteúdo real" abaixo vem dessa análise, conferida no
exemplo `docs/legacy-output/Lista_3706.txt.annotated`. Dados gerados pela 0.99 nessas colunas não devem
ser usados como se tivessem o significado do cabeçalho.

| Coluna da 0.99 | Conteúdo real na 0.99 | Campo na 1.0 |
|---|---|---|
| `PolymorphismId` | rsID | `input_id` (e `myvariant.rsid`) |
| `PolymorphismType` | classe do dbSNP (`snv`...) | sem equivalente; o tipo sai de `ref`/`alt` |
| `GeneSymbol` | primeiro gene do dbSNP | `vep.gene` (e `hgnc.symbol`) |
| `GeneId` | Entrez Gene ID do primeiro gene | sem equivalente direto; `vep.gene_id` é o ID Ensembl |
| `TranscriptRegion` | primeira classe funcional | `vep.consequence` e `vep.most_severe` |
| `NucleotideNumberingCodingDNA` | acesso do cromossomo (`NC_000001.11`), não HGVS c. | `vep.hgvsc` |
| `Chromosome` | cromossomo | `chrom` |
| `ChromosomePosition` | `cromossomo:posição` (GRCh38 no modo remoto) | `pos` (o build vai no manifesto) |
| `AncestralAllele` | código IUPAC dos alelos (ex.: `R`), não o alelo ancestral | sem equivalente; `ref` e `alt` dão os alelos |
| `Orientation` | resumo do dbSNP (`HGVS=...|SEQ=...`) | sem equivalente |
| `AssemblyBuildVersion` | número do build do dbSNP (ex.: 154), não o do genoma | `#MASSA_build` no cabeçalho |
| `AssemblyCoordStart` | posição no GRCh37 | sem equivalente (não há liftover); rode com `--assembly GRCh37` se precisar |
| `AssemblyCoordEnd` | campo de ordenação clínica do dbSNP (ex.: `0`) | sem equivalente |
| `mRNAaccession`, `mRNAversion` | SPDI com posição 0-based | `vep.transcript` |
| `Alleles` | SPDI com posição 0-based | `ref` e `alt` (1-based, normalizados) |
| `Frequency` | primeira frequência do dbSNP, sem estudo nem população | `gnomad.af` e `gnomad.af_grpmax` (ou `myvariant.gnomad_*_af`) |

O arquivo `.sum` da 0.99 contava a palavra `null` como se fosse um gene; na 1.0 não há resumo
equivalente, e as contagens saem do relatório HTML e do banco.
