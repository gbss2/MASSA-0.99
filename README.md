# MASSA

> **Somente para pesquisa.** O MASSA não foi validado para uso diagnóstico ou clínico. As classificações
> ACMG/AMP que ele mostra são sugestões calculadas a partir das bases consultadas e exigem curadoria por
> especialista. Não use a saída para decidir conduta clínica.

## O que é o MASSA

O MASSA (Multi-Agent SNP Annotation System) anota e prioriza variantes genéticas. Ele lê um VCF, BCF, gVCF,
TSV ou uma lista de rsIDs, normaliza cada variante para uma chave canônica (`build:contig:pos:ref:alt`),
consulta bases locais indexadas (ClinVar, gnomAD, AlphaMissense, REVEL, CADD, HGNC, ClinGen, OMIM, GWAS
Catalog) e, se você permitir, serviços online (Ensembl VEP, MyVariant.info, ClinPGx). Cada execução fica
gravada num arquivo DuckDB com a versão e a data de cada base usada, e pode ser exportada em TSV, JSONL,
VCF anotado, Parquet e HTML.

A arquitetura segue a do artigo original: papéis de agente JADE (interface, coordenação, enriquecimento e
bases) que conversam por mensagens. Na versão 1.0 esses agentes são adaptadores finos sobre um núcleo
Java comum (ADR-01), de modo que o mesmo pipeline roda pelo CLI, pela interface web local e pela
plataforma de agentes (`massa serve-agents`). Sobre o núcleo há filtros, evidências ACMG/AMP em pontos,
um score composto explicável, pontuação por fenótipo (HPO), análise de herança em trios, enriquecimento
de vias (ORA) e agentes de IA opcionais, desligados por padrão.

## Requisitos

- JDK 21 (para compilar e para rodar o JAR).
- Espaço em disco para as bases que você baixar (de alguns MB, como o HGNC, a centenas de GB, como o gnomAD).
- Internet só para baixar as bases e para as fontes online, que exigem `--allow-online`.

## Instalação

Com o JAR pronto:

```
java -jar massa-<versao>.jar --help
```

A partir do código-fonte:

```
./mvnw package
java -jar target/massa-<versao>.jar --help
```

Nos exemplos abaixo, `massa` significa `java -jar massa-<versao>.jar`.

## Início rápido

```
massa data download clinvar
massa data download hgnc
massa annotate --vcf amostra.vcf.gz --assembly GRCh38 --out resultado
massa serve
```

1. Baixa o ClinVar do GRCh38 (cerca de 200 MB) com conferência de MD5.
2. Baixa a tabela de genes do HGNC (cerca de 33 MB).
3. Anota o VCF com as bases instaladas e grava `resultado/massa.tsv`, `resultado/massa.html` e
   `resultado/massa.duckdb`. Bases não instaladas aparecem como `NQ` (não consultado).
4. Abre a interface web em `127.0.0.1:8765`; o endereço com o token de acesso é impresso no terminal.

O guia completo de cada comando está em [docs/guia-do-usuario.md](docs/guia-do-usuario.md) e cada campo
da saída está descrito em [docs/formato-de-saida.md](docs/formato-de-saida.md).

## Fontes de dados

| Fonte | Acesso | Licença (resumo; ver termos de cada fonte) | Como obter |
|---|---|---|---|
| ClinVar | arquivo | Domínio público (NCBI) | `massa data download clinvar` |
| HGNC | arquivo | CC0 | `massa data download hgnc` |
| AlphaMissense | arquivo (GRCh38) | CC BY 4.0 | `massa data download alphamissense` |
| HPO | arquivo | uso livre com atribuição (conferir) | `massa data download hpo` |
| Reactome | arquivo | CC BY 4.0 (conferir) | `massa data download reactome` |
| GO | arquivo | CC BY 4.0 (conferir) | manual (ver guia) |
| gnomAD | arquivo | termos de uso do gnomAD | manual (ver guia) |
| REVEL | arquivo | uso não comercial (conferir) | manual (ver guia) |
| CADD | arquivo | uso não comercial | manual, com `--accept-license cadd-noncommercial` |
| OMIM | arquivo | uso acadêmico individual; proibida redistribuição | manual, com cadastro no OMIM |
| ClinGen | arquivo | CC0 (conferir) | manual (ver guia) |
| GWAS Catalog | arquivo | termos de uso do EMBL-EBI | manual por enquanto (ver guia) |
| Ensembl VEP | API | termos de uso do EMBL-EBI | online, com `--allow-online` |
| MyVariant.info | API | licenças das fontes de origem | online, com `--allow-online` |
| ClinPGx | API | CC BY-SA 4.0 | online, com `--allow-online` |

Os itens marcados "conferir" ainda não tiveram os termos revistos por uma pessoa. A tabela completa, com
redistribuição, uso comercial e endereço dos termos, está em [DATA_LICENSES.md](DATA_LICENSES.md); o que o
MASSA guarda e envia está em [docs/privacidade.md](docs/privacidade.md).

## O que mudou em relação à 0.99

- Os modos de análise 1 a 4 do `config/masconfig.txt` foram removidos. Há um único pipeline, chamado pelo
  CLI (`massa annotate`), pela interface web (`massa serve`) ou pelos agentes (`massa serve-agents`).
- O MySQL saiu. Os resultados ficam num arquivo DuckDB por execução, sem servidor e sem senha.
- A entrada passou a ser por variante (VCF, BCF, gVCF, TSV, BED para regiões), além da lista de rsIDs,
  que agora é resolvida em alelos pelo NCBI Variation Services.
- A saída é nova: cada campo diz de qual fonte veio, e ausência (`.`), não consultado (`NQ`) e falha
  (`ERR`) são distintos. O build do genoma e a versão de cada base vão no cabeçalho. A 0.99 tinha colunas
  com conteúdo diferente do cabeçalho; a correspondência está em
  [docs/formato-de-saida.md](docs/formato-de-saida.md#colunas-da-099).
- Nenhuma chave de API ou senha fica no código; chaves opcionais vêm de variáveis de ambiente.

## Como citar

Os metadados de citação estão em [CITATION.cff](CITATION.cff) (a lista de autores ainda será
preenchida pelo responsável). Cite também a versão, a data da execução e as bases usadas, que
aparecem no cabeçalho de cada saída.

As decisões de arquitetura estão em [docs/adr](docs/adr), o histórico de mudanças em
[CHANGELOG.md](CHANGELOG.md) e o roteiro da versão 1.0 em [docs/roadmap.md](docs/roadmap.md).

## Licença

Código sob a Apache License 2.0 (ver [LICENSE](LICENSE)). O JAR executável embute dependências com
licenças próprias, como o JADE (LGPL-2.1). As bases de dados têm licenças próprias, resumidas na tabela
acima; respeitá-las é responsabilidade de quem baixa e usa os dados.
