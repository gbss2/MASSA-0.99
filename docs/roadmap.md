# Roteiro da versão 1.0

Este arquivo resume o roteiro de execução produzido pela auditoria da versão 0.99
(marcos M0 a M8, ADR-01 a ADR-15 e pendências humanas). O documento completo da
auditoria tem cerca de 250 KB e fica com o responsável do projeto; aqui ficam a
estrutura, o que foi feito em cada marco (um commit por tarefa no ramo `massa-1.0`)
e o que ainda depende de uma pessoa.

As decisões de arquitetura estão em `docs/adr/` e a lista de mudanças em `CHANGELOG.md`.

## M0: Segurança e build

- M0-T01: Remover segredos do codigo e le-los de variaveis de ambiente
- M0-T02: Limpar o repositorio de artefatos gerados
- M0-T03: Mover os fontes para o layout padrao do Maven
- M0-T04: Reescrever o pom.xml para Java 21, JAR executavel e JUnit 5
- M0-T05: Adicionar logging, teste de fumaca, checagem de vulnerabilidades e CI
- M0-T06: Trocar comparacoes de String com ==/!= por equals
- M0-T07: Atribuir o MessageTemplate nos behaviours waitRequest
- M0-T08: Deixar um unico lancador e apagar codigo morto
- M0-T09: Restringir a plataforma JADE a 127.0.0.1 e sem transporte externo
- M0-T02: Complemento com os arquivos da copia local auditada
- M0-T04: Complemento com o pom.xml da copia local auditada

## M1: Modelo de variante

- M1-T01: Criar GenomeBuild e Contigs
- M1-T02: Criar VariantKey e Spdi
- M1-T03: Implementar VariantNormalizer (trim, alinhamento a esquerda, divisao de multialelicos)
- M1-T04: Criar AnnotationValue com estado
- M1-T05: Definir o contrato AnnotationSource
- M1-T06: Criar RsId e o leitor de listas de rsIDs
- M1-T07: Resolver rsID em variantes pelo NCBI Variation Services
- M1-T08: Corrigir o cabecalho do TSV legado no modo 2
- M1-T09: Criar o conjunto de regressao cientifica de variantes
- M1-T10: Desativar os modos que produzem dado ficticio ou travam

## M2: Infraestrutura de dados e núcleo

- M2-T01: Criar HttpGateway com limite de taxa, retry e circuit breaker
- M2-T02: Criar o armazenamento DuckDB (MassaStore)
- M2-T03: Criar o cache persistente (CachingSource)
- M2-T04: Registrar a proveniencia de cada execucao
- M2-T05: Criar a fonte generica em VCF tabix e a fonte ClinVar
- M2-T06: Criar o CLI inicial e o comando massa data download
- M2-T07: Implementar AnnotationPipeline em lotes com backpressure
- M2-T08: Recriar os agentes JADE como adaptadores do nucleo
- M2-T09: Apagar o codigo legado e suas dependencias
- M2-T10: Criar o benchmark reproduzivel (massa bench)

## M3: Formatos de entrada e saída

- M3-T01: Ler VCF e BCF em streaming
- M3-T02: Tratar gVCF e BCF 2.2
- M3-T03: Ler BED e filtrar/anotar por regioes
- M3-T04: Ler TSV chrom,pos,ref,alt
- M3-T05: Escrever VCF anotado
- M3-T06: Escrever TSV e JSON Lines
- M3-T07: Exportar Parquet
- M3-T08: Gerar relatorio HTML estatico de arquivo unico

## M4: Fontes de anotação

- M4-T01: Implementar a fonte Ensembl VEP (REST) e o SourceRegistry
- M4-T02: Implementar a fonte gnomAD em arquivo local
- M4-T03: fonte MyVariant.info em lote
- M4-T04: TabixTsvSource generica e fonte AlphaMissense
- M4-T05: fonte REVEL (arquivo preparado pelo usuario)
- M4-T06: fonte CADD v1.7 e aceite de licenca
- M4-T07: tabela HGNC e fontes derivadas
- M4-T09: fonte GWAS Catalog (derivada do rsID)
- M4-T10: fonte OMIM (genemap2 do usuario)
- M4-T11: fonte ClinGen (validade e dosagem)
- M4-T08: fonte ClinPGx por gene (rota real location.genes.symbol)

## M5: Filtros, classificação e priorização

- M5-T01: filtros duros configuraveis
- M5-T02: modelo de evidencias ACMG e motor de pontos
- M5-T03: regras de frequencia BA1, BS1 e PM2
- M5-T04: PP3/BP4 in silico com um preditor por variante
- M5-T05: PVS1 simplificado e regras de contexto ClinVar
- M5-T06: score composto explicavel e ranking
- M5-T07: similaridade fenotipica HPO
- M5-T08: pedigree e modos de heranca no trio
- M5-T09: validacao com AUROC, AUPRC e spike-in
- M5-T10: enriquecimento ORA hipergeometrico
- M5-T11: cliente g:Profiler opcional

## M6: Interface (CLI e web local)

- M6-T01: completar o CLI
- M6-T02: servidor web local e API de execucoes
- M6-T03: telas de nova analise, configuracao e progresso
- M6-T04: tabela de variantes e painel de detalhe
- M6-T05: enriquecimento, exportacao, historico e visualizacao no genoma

## M7: Agentes com modelos de linguagem

- M7-T01: abstracao LlmClient, configuracao llm e auditoria
- M7-T02: PayloadGuard bloqueia dados identificaveis em modelos externos
- M7-T03: agente de literatura com citacoes verificadas
- M7-T04: agente de curadoria de fenotipo (texto livre para HPO, so local)
- M7-T05: agente de rascunho de justificativa ACMG com revisao humana
- M7-T06: controle de qualidade do VCF (metricas, alertas e comentario)
- M7-T07: avaliacao offline dos agentes (massa llm-eval)

## M8: Documentação e release

- M8-T01a: corrige VEP via Java e leitura concorrente do cache
- M8-T01: README, guia do usuario e formato de saida
- M8-T02: licencas de dados, privacidade e avisos
- M8-T03: ADRs, CHANGELOG, CITATION.cff e este resumo do roteiro
- M8-T04: versão 1.0.0, workflow de release e checklist (tag e publicação ficam com o responsável)

## Commits fora das fichas

- ADR-15: Licenca Apache-2.0
- REGRA7: respostas reais nas fixtures de VEP, MyVariant, refSNP, g:Profiler e Europe PMC
- REGRA7-2: recorte real do ClinGen e conferencia dos enderecos de download

## Regras do roteiro seguidas na execução

- Um commit por tarefa, com o identificador da tarefa na mensagem.
- `./mvnw verify` verde antes de cada commit.
- Nada de segredo no código; chaves só por variáveis de ambiente (ADR-12).
- Decisões tomadas durante a execução (versões trocadas, nomes de campos de API confirmados, rotas reais) registradas na mensagem do commit e copiadas para os ADRs (regras 6 e 7).
- Passos marcados [HUMANO] não foram feitos pelo executor.

## Pendências humanas (seção 8.1 do roteiro)

| Id | Pendência | Situação |
|---|---|---|
| H-1 | Revogar as chaves antigas que estavam no código da 0.99 | Pendente. Bloqueia a publicação. |
| H-2 | Escolher a licença do código | Escolha delegada em 15/12/2026; Apache-2.0 adotada (ADR-15). Falta conferir a compatibilidade com o JADE (LGPL-2.1) embutido no JAR. |
| H-3 | Conferir os limiares de REVEL e AlphaMissense na publicação original | Pendente. |
| H-4 | Conferir as licenças das bases marcadas (NV) em `DATA_LICENSES.md` | Pendente. |
| H-5 | Publicar a errata da 0.99 (F-02, F-03) | Pendente. |
| H-6 | Revisar os casos da avaliação offline dos agentes (`docs/llm-eval.md`) | Pendente. |
| H-7 | Preencher os autores em `CITATION.cff` | Pendente. |
| — | Colocar `igv.min.js` para a visualização no genoma | Pendente (passo manual). |
| — | Criar e enviar a tag `v1.0.0` | Pendente; só depois de H-1. |
