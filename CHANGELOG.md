# Changelog

Todas as mudanças relevantes deste projeto ficam neste arquivo.
O formato segue o [Keep a Changelog](https://keepachangelog.com/pt-BR/1.1.0/)
e o projeto usa [versionamento semântico](https://semver.org/lang/pt-BR/).

## [1.0.0] - não publicada

Reescrita a partir da versão 0.99, seguindo o roteiro da auditoria
(`docs/roadmap.md`). As decisões de arquitetura estão em `docs/adr/`.

### Adicionado

- M0-T05: logging com SLF4J e Logback, teste de fumaça, checagem de vulnerabilidades e CI.
- M1-T01: `GenomeBuild` e `Contigs` (GRCh38 e GRCh37, contigs sem `chr`, `MT`).
- M1-T02: chave canônica `VariantKey` e conversão `Spdi`.
- M1-T03: `VariantNormalizer` (aparar alelos, alinhar à esquerda, dividir multialélicos).
- M1-T04: `AnnotationValue` com estado (presente, ausente, não consultado, erro).
- M1-T05: contrato `AnnotationSource`.
- M1-T06: `RsId` e leitor de listas de rsIDs.
- M1-T07: resolução de rsID em variantes pelo NCBI Variation Services.
- M1-T09: conjunto de regressão científica de variantes.
- M2-T01: `HttpGateway` com limite de taxa, novas tentativas e circuit breaker.
- M2-T02: armazenamento local em DuckDB (`MassaStore`).
- M2-T03: cache persistente das respostas de API (`CachingSource`).
- M2-T04: registro da proveniência de cada execução.
- M2-T05: fonte genérica em VCF com tabix e fonte ClinVar.
- M2-T06: CLI inicial e `massa data download`.
- M2-T07: `AnnotationPipeline` em lotes com controle de fluxo.
- M2-T10: benchmark reproduzível (`massa bench`).
- M3-T01: leitura de VCF e BCF em streaming.
- M3-T02: suporte a gVCF e checagem de BCF 2.2.
- M3-T03: leitura de BED e filtro por regiões.
- M3-T04: leitura de TSV com chrom, pos, ref e alt.
- M3-T05: escrita de VCF anotado.
- M3-T06: escrita de TSV e JSON Lines.
- M3-T07: exportação Parquet.
- M3-T08: relatório HTML estático de arquivo único.
- M4-T01: fonte Ensembl VEP (REST) e `SourceRegistry`.
- M4-T02: fonte gnomAD em arquivo local.
- M4-T03: fonte MyVariant.info em lote.
- M4-T04: fonte genérica `TabixTsvSource` e fonte AlphaMissense.
- M4-T05: fonte REVEL (arquivo preparado pelo usuário).
- M4-T06: fonte CADD v1.7 com aceite de licença.
- M4-T07: tabela HGNC e fontes derivadas por gene.
- M4-T08: fonte ClinPGx por gene.
- M4-T09: fonte GWAS Catalog (derivada do rsID).
- M4-T10: fonte OMIM (arquivo genemap2 do usuário).
- M4-T11: fonte ClinGen (validade gene-doença e dosagem).
- M5-T01: filtros duros configuráveis.
- M5-T02: modelo de evidências ACMG e motor de pontos.
- M5-T03: regras de frequência BA1, BS1 e PM2.
- M5-T04: regras in silico PP3 e BP4 com um preditor por variante.
- M5-T05: PVS1 simplificado e regras de contexto do ClinVar.
- M5-T06: score composto explicável e ranking.
- M5-T07: similaridade fenotípica por HPO.
- M5-T08: pedigree e modos de herança em trio.
- M5-T09: validação com AUROC, AUPRC e spike-in.
- M5-T10: enriquecimento ORA hipergeométrico.
- M5-T11: cliente opcional do g:Profiler.
- M6-T01: CLI completo (annotate, export, runs, qc, validate, enrich, serve, serve-agents, llm-eval).
- M6-T02: servidor web local e API de execuções.
- M6-T03: telas de nova análise, configuração e progresso.
- M6-T04: tabela de variantes e painel de detalhe.
- M6-T05: telas de enriquecimento, exportação, histórico e visualização no genoma.
- M7-T01: abstração `LlmClient`, bloco `llm` desligado por padrão e auditoria das chamadas.
- M7-T03: agente de literatura com citações conferidas.
- M7-T04: agente de curadoria de fenótipo (texto livre para HPO, só com modelo local).
- M7-T05: agente de rascunho de justificativa ACMG com revisão humana.
- M7-T06: controle de qualidade do VCF (métricas, alertas e comentário).
- M7-T07: avaliação offline dos agentes (`massa llm-eval`).
- M8-T01: README, guia do usuário e descrição do formato de saída.
- M8-T02: `DATA_LICENSES.md`, `docs/privacidade.md` e teste dos avisos de uso em pesquisa.
- M8-T03: registros de decisão (`docs/adr/`), este changelog, `CITATION.cff` e `docs/roadmap.md`.

### Alterado

- M0-T03: fontes movidos para o layout padrão do Maven.
- M0-T04: `pom.xml` reescrito para Java 21, JAR executável e JUnit 5; JADE 4.5.0 trocado por 4.6.0.
- ADR-15: código licenciado sob a Apache License 2.0.
- M2-T08: agentes JADE recriados como adaptadores finos do núcleo, com conteúdo ACL em JSON.
- M8-T04: versão 1.0.0 e workflow de release.
- CI: JADE passa a vir do Maven Central (`net.sf.ingenias:jade:4.3`), porque o repositório Maven do JADE (jade.tilab.com) não responde no GitHub Actions; o CI baixa o Maven do wrapper com novas tentativas e o job tem limite de 30 minutos.

### Removido

- M0-T02: artefatos gerados que estavam versionados.
- M0-T08: lançadores duplicados e código morto.
- M1-T10: modos que produziam dado fictício ou travavam.
- M2-T09: código legado, MySQL e dependências sem uso (incluindo BioEnrichment).

### Corrigido

- M0-T06: comparações de `String` com `==` e `!=` trocadas por `equals`.
- M0-T07: `MessageTemplate` atribuído nos behaviours `waitRequest`.
- M1-T08: cabeçalho do TSV legado no modo 2.
- REGRA7: fixtures de VEP, MyVariant, refSNP, g:Profiler e Europe PMC trocadas por respostas reais, com os ajustes que elas exigiram.
- REGRA7-2: recorte real do ClinGen e endereços de download conferidos.
- M8-T01a: chamadas ao VEP pelo cliente HTTP do Java e leitura concorrente do cache.

### Segurança

- M0-T01: segredos removidos do código e lidos de variáveis de ambiente. As chaves antigas ainda precisam ser revogadas pelo responsável.
- M0-T09: plataforma JADE restrita a 127.0.0.1 e sem transporte externo.
- M7-T02: `PayloadGuard` bloqueia dados identificáveis em pedidos a modelos externos.

[1.0.0]: https://github.com/gbss2/MASSA-0.99
