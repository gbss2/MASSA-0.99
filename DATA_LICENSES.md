# Licenças das bases de dados

O código do MASSA é Apache-2.0 (ver `LICENSE`). As bases e os serviços abaixo têm termos próprios, que
valem para quem baixa ou consulta os dados. O MASSA não redistribui nenhuma base: ele baixa da fonte
oficial (ou pede que você baixe) para a sua máquina.

**Situação da conferência.** As linhas foram preenchidas em 18/12/2026 a partir do código
(`DataCatalog`, `SourceRegistry`) e das fontes citadas na auditoria de 16/11/2026. Linhas marcadas
**(NV)** ainda não foram conferidas por uma pessoa nos sites oficiais (pendência H-4). Antes de publicar
resultados ou usar o MASSA comercialmente, confira cada termo no endereço da coluna "Termos". Em
18/12/2026 abri as páginas de termos do NCBI, gnomAD, REVEL, HGNC, Reactome, GO, EMBL-EBI, ClinPGx e
g:Profiler (responderam); as do OMIM, CADD, ClinGen, MyVariant.info e Europe PMC não puderam ser abertas
daqui. Abrir a página não substitui ler os termos.

## Bases baixadas ou preparadas localmente (`DataCatalog`)

| Fonte | Licença | Pode redistribuir | Uso comercial | Termos | Conferência |
|---|---|---|---|---|---|
| clinvar | domínio público (NCBI) | sim | sim | https://www.ncbi.nlm.nih.gov/home/about/policies/ | 18/12/2026 (NV) |
| gnomad | termos de uso do gnomAD | sim, com citação (NV) | sim (NV) | https://gnomad.broadinstitute.org/terms | 18/12/2026 (NV) |
| revel | uso não comercial | não (NV) | licença | https://sites.google.com/site/revelgenomics/downloads | 18/12/2026 (NV) |
| cadd | uso não comercial | não | licença | https://cadd.gs.washington.edu/download | 16/11/2026 (auditoria) |
| hgnc | CC0 | sim | sim | https://www.genenames.org/about/ | 18/12/2026 (NV) |
| hpo | licença própria do HPO, uso livre com atribuição | sim, sem alterar a ontologia (NV) | sim, com atribuição (NV) | https://hpo.jax.org/ | 18/12/2026 (NV) |
| reactome | CC BY 4.0 | sim, com atribuição | sim | https://reactome.org/license | 18/12/2026 (NV) |
| go | CC BY 4.0 | sim, com atribuição | sim | https://geneontology.org/docs/go-citation-policy/ | 18/12/2026 (NV) |
| gwas | termos de uso do EMBL-EBI | sim, com citação (NV) | sim (NV) | https://www.ebi.ac.uk/about/terms-of-use | 18/12/2026 (NV) |
| omim | uso acadêmico individual, com cadastro | não | licença | https://omim.org/downloads | 16/11/2026 (auditoria) |
| clingen | CC0 | sim (NV) | sim (NV) | https://search.clinicalgenome.org/kb/downloads | 18/12/2026 (NV) |
| alphamissense | CC BY 4.0 | sim, com atribuição | sim | https://zenodo.org/records/10813168 | 16/11/2026 (auditoria) |

## Fontes de anotação (`SourceRegistry`)

As fontes de arquivo usam as bases da tabela acima. As fontes online só são consultadas com
`--allow-online`.

| Fonte | Acesso | Licença | Pode redistribuir | Uso comercial | Termos | Conferência |
|---|---|---|---|---|---|---|
| clinvar | arquivo | ver tabela acima | sim | sim | https://www.ncbi.nlm.nih.gov/home/about/policies/ | 18/12/2026 (NV) |
| gnomad | arquivo | ver tabela acima | sim, com citação (NV) | sim (NV) | https://gnomad.broadinstitute.org/terms | 18/12/2026 (NV) |
| alphamissense | arquivo | CC BY 4.0 | sim, com atribuição | sim | https://zenodo.org/records/10813168 | 16/11/2026 (auditoria) |
| revel | arquivo | uso não comercial | não (NV) | licença | https://sites.google.com/site/revelgenomics/downloads | 18/12/2026 (NV) |
| cadd | arquivo | uso não comercial | não | licença | https://cadd.gs.washington.edu/download | 16/11/2026 (auditoria) |
| hgnc | arquivo | CC0 | sim | sim | https://www.genenames.org/about/ | 18/12/2026 (NV) |
| gwas | arquivo | termos de uso do EMBL-EBI | sim, com citação (NV) | sim (NV) | https://www.ebi.ac.uk/about/terms-of-use | 18/12/2026 (NV) |
| omim | arquivo | uso acadêmico individual | não | licença | https://omim.org/downloads | 16/11/2026 (auditoria) |
| clingen | arquivo | CC0 | sim (NV) | sim (NV) | https://search.clinicalgenome.org/kb/downloads | 18/12/2026 (NV) |
| vep | API (Ensembl REST) | termos de uso do EMBL-EBI | sim, com citação (NV) | sim (NV) | https://www.ebi.ac.uk/about/terms-of-use | 18/12/2026 (NV) |
| myvariant | API (MyVariant.info) | licença de cada fonte agregada (ex.: dbNSFP tem licença acadêmica e comercial separadas) | depende da fonte | depende da fonte | https://myvariant.info/ | 18/12/2026 (NV) |
| clinpgx | API (ClinPGx) | CC BY-SA 4.0 | sim, com atribuição e mesma licença (NV) | sim, com atribuição e mesma licença (NV) | https://www.clinpgx.org/page/dataUsagePolicy | 18/12/2026 (NV) |

## Outros serviços consultados

| Serviço | Uso no MASSA | Termos | Conferência |
|---|---|---|---|
| NCBI Variation Services (dbSNP) | resolver rsIDs em alelos (`annotate --rs`) | https://www.ncbi.nlm.nih.gov/home/about/policies/ | 18/12/2026 (NV) |
| g:Profiler | enriquecimento opcional (`enrich --gprofiler`) | https://biit.cs.ut.ee/gprofiler/page/privacy-policy | 18/12/2026 (NV) |
| Europe PMC e PubMed (E-utilities) | agente de literatura; os resumos têm direitos dos editores | https://europepmc.org/Copyright e https://www.ncbi.nlm.nih.gov/home/about/policies/ | 18/12/2026 (NV) |

## Avisos que o MASSA mostra

- Toda saída e a interface web trazem o aviso de uso só em pesquisa.
- Saídas que usam OMIM levam no rodapé o aviso de uso acadêmico e proibição de redistribuição.
- O download do CADD exige `--accept-license cadd-noncommercial`.
