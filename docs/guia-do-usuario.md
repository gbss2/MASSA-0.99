# Guia do usuário do MASSA

> Somente para pesquisa; não validado para uso diagnóstico. Classificações e scores são sugestões que
> exigem curadoria por especialista.

Nos exemplos, `massa` significa `java -jar massa-<versao>.jar`. Todas as opções abaixo foram copiadas da
saída de `massa <comando> --help`. Todo comando aceita `-h/--help` e `-V/--version`.

## Códigos de saída

| Código | Significado |
|---|---|
| 0 | sucesso |
| 1 | erro inesperado (a mensagem e o rastreio vão para a saída de erro) |
| 2 | uso incorreto: opção inválida, combinação proibida ou agente de IA desligado |
| 3 | base não instalada, base de download manual ou licença não aceita |
| 4 | a execução terminou, mas alguma fonte falhou em uma ou mais variantes (campos `ERR`) |

## Offline e online: o que sai da sua máquina

Por padrão o MASSA trabalha só com arquivos locais e nada sobre as variantes sai da máquina. As exceções
são estas, e cada uma exige uma ação explícita:

| Situação | O que é enviado | Para onde |
|---|---|---|
| `annotate --allow-online --sources vep` | coordenadas e alelos (chrom, pos, ref, alt) em lotes | rest.ensembl.org |
| `annotate --allow-online --sources myvariant` | variantes em notação HGVS genômica (`chr1:g.123A>G`) | myvariant.info |
| `annotate --allow-online --sources clinpgx` | símbolos dos genes (vindos do VEP) | api.clinpgx.org |
| `annotate --rs` | os rsIDs da lista (sem genótipos) | api.ncbi.nlm.nih.gov (NCBI Variation Services) |
| `enrich --gprofiler --allow-online` | lista de genes e universo | biit.cs.ut.ee (g:Profiler) |
| `llm-eval --agent literature --allow-online` | gene e alteração de cada caso | Europe PMC e PubMed (E-utilities) |
| agentes de IA com modelo fora de 127.0.0.1 | só o pacote permitido pelo PayloadGuard (gene, HGVS, consequência, HPO, evidências), uma variante por vez | o servidor do bloco `llm` |
| `data download` | nada sobre as variantes; só baixa arquivos | sites de cada base |

Genótipos, IDs de amostra, nomes de arquivo e o conteúdo do VCF não são enviados por nenhuma dessas rotas.
Detalhes em [privacidade.md](privacidade.md).

## massa data download

Baixa uma base para `massa-data/<base>/<build>/` (ou para `--dir`). Confere MD5 quando a base publica
um, indexa com tabix quando preciso e registra a base em `massa-data/manifest.json`.

```
Usage: massa data download [-hV] [--assembly=<assembly>] [--dir=<dir>]
                           [--accept-license=<accepted>[,<accepted>...]]...
                           <name>
Baixa uma base (ex.: clinvar)
      <name>        nome da base
      --accept-license=<accepted>[,<accepted>...]
                    licencas aceitas (ex.: cadd-noncommercial)
      --assembly=<assembly>

      --dir=<dir>
  -h, --help        Show this help message and exit.
  -V, --version     Print version information and exit.
```

Bases com download automático: `clinvar`, `hgnc`, `hpo`, `reactome`, `alphamissense` (só GRCh38). As
demais são manuais: o comando imprime as instruções e sai com código 3.

```
massa data download clinvar --assembly GRCh38
massa data download hgnc
massa data download gnomad          # imprime onde baixar; sai com 3
```

### Bases de preparo manual

- **gnomAD:** baixe os VCFs de sítios do gnomAD v4.1 (exomas ou genomas), um por cromossomo, de
  https://gnomad.broadinstitute.org/downloads para `massa-data/gnomad/<build>/`. São centenas de GB; um
  subconjunto de cromossomos funciona, e cromossomos sem arquivo ficam `NQ`.
- **REVEL:** baixe de https://sites.google.com/site/revelgenomics/downloads (uso não comercial; confira os
  termos). Converta para TSV com as colunas `chrom, pos, ref, alt, revel` na coordenada do build, ordene,
  comprima com `bgzip`, indexe com `tabix -s1 -b2 -e2 -S1` e copie `revel_grch38.tsv.gz` e o `.tbi` para
  `massa-data/revel/GRCh38/` (ou `revel_grch37.tsv.gz` em `GRCh37/`).
- **CADD:** baixe `whole_genome_SNVs.tsv.gz` e o `.tbi` (CADD v1.7) de https://cadd.gs.washington.edu/download
  para `massa-data/cadd/<build>/` (81 GB). Livre só para uso não comercial; o MASSA pede
  `--accept-license cadd-noncommercial` para registrar o aceite.
- **OMIM:** cadastre-se em https://omim.org/downloads, baixe `genemap2.txt` com seu token pessoal e copie
  para `massa-data/omim/genemap2.txt`. O MASSA não baixa nem redistribui dados do OMIM, e o rodapé de toda
  saída que usar OMIM lembra a restrição.
- **ClinGen:** baixe os CSVs de validade gene-doença e de sensibilidade a dosagem em
  https://search.clinicalgenome.org/kb/gene-validity/download e
  https://search.clinicalgenome.org/kb/gene-dosage/download e salve como
  `massa-data/clingen/gene_validity.csv` e `massa-data/clingen/dosage.csv`.
- **GO:** gere um GMT por gene (BP, MF ou CC) com símbolos HGNC a partir das anotações mensais de
  https://geneontology.org/docs/download-go-annotations/ e salve em `massa-data/go/`.
- **GWAS Catalog:** o endereço de download embutido devolveu 404 em 18/12/2026, e o novo arquivo do
  catálogo fica num servidor que ainda não foi conferido. Até a correção, coloque o TSV de associações em
  `massa-data/gwas/<build>/`.

## massa data list

Lista as bases instaladas com tamanho, data de download e licença.

```
Usage: massa data list [-hV] [--dir=<dir>]
Lista as bases instaladas
      --dir=<dir>
  -h, --help        Show this help message and exit.
  -V, --version     Print version information and exit.
```

```
massa data list
```

## massa annotate

Lê a entrada, normaliza cada variante, anota com as fontes escolhidas e, salvo `--no-prioritize`, aplica
filtros, evidências ACMG/AMP em pontos, score composto e, se houver `.gmt` e HGNC, enriquecimento de vias.
Grava tudo em `<out>/massa.duckdb` e nos formatos pedidos.

```
Usage: massa annotate [-hV] [--allow-online] [--no-enrich] [--no-prioritize]
                      [--assembly=<assembly>] [--bed=<bed>] [--config=<config>]
                      [--data-dir=<dataDir>] [--db=<db>] [--fasta=<fasta>]
                      --out=<out> [--ped=<ped>] [--rs=<rs>] [--sample=<sample>]
                      [--tsv=<tsv>] [--vcf=<vcf>] [--format=<formats>[,
                      <formats>...]]... [--hpo=<hpo>[,<hpo>...]]...
                      [--sources=<sources>[,<sources>...]]...
Anota e prioriza variantes de um VCF, TSV ou lista de rsIDs
      --allow-online         permite fontes que enviam variantes a servicos
                               externos (ex.: vep)
      --assembly=<assembly>  GRCh38 ou GRCh37; para --rs o padrao e GRCh38
      --bed=<bed>            BED: anota so as variantes dentro das regioes
      --config=<config>      YAML que sobrepoe o default.yaml (chaves
                               desconhecidas sao erro)
      --data-dir=<dataDir>   bases baixadas por 'massa data'
      --db=<db>              arquivo DuckDB (padrao: <out>/massa.duckdb)
      --fasta=<fasta>        FASTA indexada (.fai) do build; necessaria para
                               indels
      --format=<formats>[,<formats>...]
                             saidas em --out: vcf, tsv, jsonl, parquet, html
                               (padrao: tsv,html)
  -h, --help                 Show this help message and exit.
      --hpo=<hpo>[,<hpo>...] termos HPO do paciente, ex.: HP:0001250,HP:0001263
      --no-enrich            nao roda o enriquecimento de vias
      --no-prioritize        so anota: sem filtros, evidencias e ranking
      --out=<out>            diretorio de saida
      --ped=<ped>            PED do trio (so com --vcf); ativa a analise de
                               heranca
      --rs=<rs>              arquivo com um rsID por linha
      --sample=<sample>      amostra do VCF cujo genotipo e guardado (padrao: a
                               primeira)
      --sources=<sources>[,<sources>...]
                             fontes (padrao: as instaladas entre clinvar,
                               alphamissense,revel,gnomad,hgnc,clingen)
      --tsv=<tsv>            TSV ou CSV com cabecalho chrom,pos,ref,alt[,id];
                               exige --assembly
  -V, --version              Print version information and exit.
      --vcf=<vcf>            VCF, VCF.gz ou BCF; nao precisa de indice
```

- Informe exatamente uma entrada: `--vcf`, `--tsv` ou `--rs`.
- O build vem do cabeçalho do VCF; quando o VCF não declara, `--assembly` é obrigatório. Não há liftover.
- Indels fora da forma canônica precisam de `--fasta` (FASTA indexada com `.fai`); sem ela a variante é
  listada como falha de normalização e fica de fora.
- Alelos simbólicos (`<DEL>`, `*`) e contigs fora dos cromossomos primários são contados e ignorados.
- Sem `--sources`, o MASSA usa as bases instaladas entre clinvar, alphamissense, revel, gnomad, hgnc e
  clingen, e avisa quais faltam. Fontes online só entram com `--allow-online`.
- Filtros, pesos do score e limiares vêm de `default.yaml` e podem ser sobrepostos por `--config`; chaves
  desconhecidas são erro.

```
massa annotate --vcf amostra.vcf.gz --assembly GRCh38 --out resultado
massa annotate --tsv variantes.tsv --assembly GRCh38 --bed painel.bed --out resultado --format tsv
massa annotate --rs lista.txt --out resultado --allow-online --sources vep,hgnc,clinpgx,myvariant --format tsv,jsonl
massa annotate --vcf trio.vcf.gz --ped trio.ped --hpo HP:0001250,HP:0001263 --fasta GRCh38.fa --out resultado
```

O TSV de entrada tem cabeçalho com `chrom, pos, ref, alt` e opcionalmente `id`, em qualquer ordem e
caixa; linhas inválidas são relatadas pelo número e puladas. A lista de rsIDs tem um rsID por linha;
linhas começadas por `#` são comentários.

Ao fim, o comando imprime uma linha JSON com `run_id`, o caminho do banco, as saídas e as falhas por fonte.

## massa export

Exporta de novo uma execução já gravada, em outros formatos.

```
Usage: massa export [-hV] --db=<db> --out=<out> --run=<runId>
                    [--format=<formats>[,<formats>...]]...
Exporta uma execucao ja gravada no DuckDB
      --db=<db>       arquivo DuckDB
      --format=<formats>[,<formats>...]
                      vcf, tsv, jsonl, parquet, html (padrao: tsv,html)
  -h, --help          Show this help message and exit.
      --out=<out>     diretorio de saida
      --run=<runId>   run_id (veja 'massa runs')
  -V, --version       Print version information and exit.
```

```
massa export --db resultado/massa.duckdb --run <run_id> --out exportado --format parquet,jsonl
```

## massa runs

Lista as execuções gravadas num banco.

```
Usage: massa runs [-hV] --db=<db>
Lista as execucoes gravadas no DuckDB
      --db=<db>   arquivo DuckDB
  -h, --help      Show this help message and exit.
  -V, --version   Print version information and exit.
```

```
massa runs --db resultado/massa.duckdb
```

## massa serve

Abre a interface web local. Ela só escuta em 127.0.0.1 e exige o token impresso no terminal; abra o
endereço `http://127.0.0.1:<porta>/?token=...` no navegador da mesma máquina. Cada execução fica em
`<work-dir>/<run_id>/`. Para apagar uma execução, use o botão de excluir na interface
(`DELETE /api/runs/{id}`) ou apague a pasta.

```
Usage: massa serve [-hV] [--data-dir=<dataDir>] [--fasta=<fasta>]
                   [--port=<port>] [--work-dir=<workDir>]
Interface web local (somente 127.0.0.1, com token)
      --data-dir=<dataDir>   bases baixadas por 'massa data'
      --fasta=<fasta>        FASTA indexada do build (normalizacao de indels e
                               visualizacao no genoma)
  -h, --help                 Show this help message and exit.
      --port=<port>          porta (padrao 8765)
  -V, --version              Print version information and exit.
      --work-dir=<workDir>   diretorio das execucoes
```

```
massa serve --data-dir massa-data --work-dir execucoes
```

A visualização no genoma (IGV) precisa de `--fasta` ou de execução com fontes online, e do arquivo
`igv.min.js`, que não acompanha o MASSA.

## massa serve-agents

Roda a mesma anotação pela plataforma de agentes JADE (papéis de interface, coordenação, enriquecimento
e bases), presa a 127.0.0.1. Usa uma lista de rsIDs, resolvidos pelo NCBI.

```
Usage: massa serve-agents [-hV] [--assembly=<assembly>] [--data-dir=<dataDir>]
                          [--fasta=<fasta>] [--hgnc=<hgnc>] --out=<out>
                          [--port=<port>] --rs=<rs> [--gmt=<gmt>]...
                          [--sources=<sources>[,<sources>...]]...
Anota uma lista de rsIDs pelos agentes JADE
      --assembly=<assembly>
      --data-dir=<dataDir>
      --fasta=<fasta>
      --gmt=<gmt>            GMT para o enriquecimento (repita); exige --hgnc
  -h, --help                 Show this help message and exit.
      --hgnc=<hgnc>          hgnc_complete_set.json: simbolos e universo (genes
                               codificantes)
      --out=<out>
      --port=<port>          porta local da plataforma (so 127.0.0.1)
      --rs=<rs>
      --sources=<sources>[,<sources>...]

  -V, --version              Print version information and exit.
```

```
massa serve-agents --rs lista.txt --out agentes --sources clinvar,hgnc --hgnc massa-data/hgnc/GRCh38/hgnc_complete_set.json
```

## massa enrich

Teste hipergeométrico unilateral com correção de Benjamini-Hochberg sobre os genes das variantes aprovadas
de uma execução. O universo é o conjunto de genes codificantes do HGNC (`--hgnc`) ou a lista de
`--universe`. Listas derivadas de variantes favorecem genes longos; o comando avisa isso.

```
Usage: massa enrich [-hV] [--allow-online] [--gprofiler] --db=<db>
                    [--hgnc=<hgnc>] --run=<run> [--top=<top>]
                    [--universe=<universeFile>] --gmt=<gmt> [--gmt=<gmt>]...
Enriquecimento (ORA hipergeometrico) dos genes das variantes aprovadas de uma
execucao
      --allow-online   permite enviar a lista de genes a um servico externo
      --db=<db>
      --gmt=<gmt>      arquivo GMT; repita para varias colecoes
      --gprofiler      consulta tambem o g:Profiler (envia a lista de genes e o
                         universo; exige --allow-online)
  -h, --help           Show this help message and exit.
      --hgnc=<hgnc>    hgnc_complete_set.json: padroniza simbolos; universo =
                         genes codificantes
      --run=<run>
      --top=<top>
      --universe=<universeFile>
                       um gene por linha (ex.: genes do painel ou do BED);
                         substitui o do HGNC
  -V, --version        Print version information and exit.
```

```
massa enrich --db resultado/massa.duckdb --run <run_id> --gmt ReactomePathways.gmt --hgnc massa-data/hgnc/GRCh38/hgnc_complete_set.json
```

## massa qc

Controle de qualidade de uma execução: Ti/Tv, razão het/hom, fração de variantes filtradas, sexo declarado
no PED contra heterozigose no X e número de variantes. Só avisa; não bloqueia nada. Os limiares estão no
bloco `qc` do `default.yaml` e ainda precisam ser conferidos com a literatura e o protocolo do laboratório.

```
Usage: massa qc [-hV] [--comment] [--config=<config>] [--data-type=<dataType>]
                --db=<db> [--ped=<ped>] --run=<runId>
Controle de qualidade de uma execucao (so avisa, nao bloqueia)
      --comment           pede comentarios dos alertas ao modelo local (llm.
                            enabled)
      --config=<config>   YAML do usuario
      --data-type=<dataType>
                          wgs, wes ou panel (padrao: wgs)
      --db=<db>           arquivo DuckDB
  -h, --help              Show this help message and exit.
      --ped=<ped>         PED para conferir o sexo declarado
      --run=<runId>       run_id (veja 'massa runs')
  -V, --version           Print version information and exit.
```

```
massa qc --db resultado/massa.duckdb --run <run_id> --data-type wes
```

## massa validate

Mede AUROC, AUPRC e recall@k do score de uma execução contra variantes rotuladas (`vkey<TAB>P|LP|B|LB`).
Ver `docs/validation.md`.

```
Usage: massa validate [-hV] [--spike-in] --db=<db> [--k=<k>] --labels=<labels>
                      --run=<run>
Mede AUROC, AUPRC e recall@k do score contra variantes rotuladas (ver
docs/validation.md)
      --db=<db>           banco de uma execucao do annotate
  -h, --help              Show this help message and exit.
      --k=<k>
      --labels=<labels>   TSV: vkey<TAB>P|LP|B|LB
      --run=<run>         run_id
      --spike-in          insere cada positivo no fundo (nao rotulados +
                            negativos) e mede recall@k
  -V, --version           Print version information and exit.
```

```
massa validate --db resultado/massa.duckdb --run <run_id> --labels rotulos.tsv --k 10
```

## massa bench

Mede o desempenho do pipeline com variantes sorteadas do ClinVar instalado. Ver `docs/benchmarks.md`.

```
Usage: massa bench [-hV] [--allow-online] [--header] [--assembly=<assembly>]
                   [--clinvar=<clinvar>] [--data-dir=<dataDir>]
                   [--fasta=<fasta>] --n=<n> [--seed=<seed>] --sources=<sources>
                   [,<sources>...] [--sources=<sources>[,<sources>...]]...
Mede o desempenho do pipeline com variantes amostradas do ClinVar
      --allow-online         permite fontes que enviam variantes a servicos
                               externos
      --assembly=<assembly>
      --clinvar=<clinvar>    VCF do ClinVar (bgzip + tabix); padrao: o
                               instalado em --data-dir
      --data-dir=<dataDir>
      --fasta=<fasta>        FASTA indexada do build; necessaria para indels
                               fora da forma canonica
  -h, --help                 Show this help message and exit.
      --header               imprime antes a linha de cabecalho
      --n=<n>                numero de variantes
      --seed=<seed>
      --sources=<sources>[,<sources>...]
                             fontes, ex.: clinvar
  -V, --version              Print version information and exit.
```

```
massa bench --n 10000 --sources clinvar,alphamissense --header
```

## massa llm-eval

Avalia um agente de IA com casos de referência e acrescenta o resultado a `docs/llm-eval.md`. Exige o bloco
`llm` ligado (`llm.enabled: true`) num YAML passado por `--config`; com ele desligado, sai com código 2.
Ver `docs/llm-eval.md`.

```
Usage: massa llm-eval [-hV] [--allow-online] --agent=<agent>
                      [--assembly=<assembly>] [--audit-db=<auditDb>]
                      --cases=<cases> [--config=<config>] [--data=<data>]
                      [--out=<out>]
Avalia um agente de IA com casos de referencia (execucao manual; usa o modelo
do bloco llm)
      --agent=<agent>        literature, hpo ou acmg
      --allow-online         literature: permite consultar o Europe PMC e o
                               PubMed (envia gene e alteracao dos casos)
      --assembly=<assembly>  build da ontologia HPO (padrao: GRCh38)
      --audit-db=<auditDb>   DuckDB do registro de chamadas (padrao:
                               llm-eval-audit.duckdb)
      --cases=<cases>        arquivo .jsonl de casos (ex.:
                               src/test/resources/llm-eval/hpo.jsonl)
      --config=<config>      YAML do usuario (bloco llm)
      --data=<data>          diretorio de dados (hpo: <data>/hpo/<assembly>/hp.
                               obo)
  -h, --help                 Show this help message and exit.
      --out=<out>            Markdown onde acrescentar o resultado (padrao:
                               docs/llm-eval.md)
  -V, --version              Print version information and exit.
```

```
massa llm-eval --agent hpo --cases src/test/resources/llm-eval/hpo.jsonl --config meu.yaml --data massa-data
```

## Agentes de IA (opcional)

Os agentes de literatura, curadoria de HPO, rascunho de justificativa ACMG e comentário de QC ficam
desligados por padrão. Para ligá-los, crie um YAML com o bloco `llm`:

```
llm:
  enabled: true
  base_url: "http://127.0.0.1:11434/v1"   # servidor local compatível com a API OpenAI
  model: "<nome do modelo>"
  api_key_env: "MASSA_LLM_API_KEY"        # nome da variável de ambiente, nunca a chave
```

Toda chamada é registrada (tabela `llm_audit`). A curadoria de HPO e o comentário de QC só aceitam
modelo local. Com modelo externo, o PayloadGuard só deixa sair gene, HGVS, consequência, termos HPO e
evidências, uma variante por vez, e recusa textos com IDs de amostra, nomes de arquivo, CPF, e-mail ou
datas. Tudo o que os agentes produzem fica como rascunho até a revisão de uma pessoa.
