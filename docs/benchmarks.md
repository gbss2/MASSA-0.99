# Benchmarks do MASSA

Medidos com `massa bench`, que amostra variantes do ClinVar instalado (reservoir sampling com
semente fixa), roda o pipeline em um banco DuckDB temporario e imprime uma linha TSV.

```
java -Xmx2g -jar target/massa-*.jar bench --n 100000 --sources clinvar --seed 42 --header
```

Colunas: `n`, `sources`, `segundos` (so o pipeline, sem a amostragem), `variantes_por_s`,
`heap_max_mb` (maior uso de heap visto pelo `MemoryMXBean`, amostrado a cada 50 ms),
`erros_por_fonte`, versao do MASSA, `os.name`, processadores.

O benchmark padrao nao usa fontes `API` (que enviam variantes a servicos externos); elas exigem
`--allow-online`.

## 2026-12-16: ClinVar sintetico (sem rede)

Maquina: Linux, Intel Xeon @ 2.30 GHz, 4 processadores, 15 GB de RAM; Java 21; `-Xmx2g`.

O ClinVar real nao pode ser baixado neste ambiente. Estas linhas usam um VCF com a forma do
ClinVar gerado por `massa.bench.FakeClinvar` (teste): 3 000 000 de SNVs espalhados pelos
cromossomos 1-22, X e Y do GRCh38, bgzip + tabix, 62 MB. Nao substitui a medicao com o arquivo
real (que tem indels e INFO maiores).

```
java -cp target/test-classes:target/classes:<classpath de teste> massa.bench.FakeClinvar clinvar_fake.vcf.gz 3000000 2026
java -Xmx2g -jar target/massa-0.99.1-SNAPSHOT.jar bench --n <N> --sources clinvar --seed 42 --clinvar clinvar_fake.vcf.gz
```

| n | sources | segundos | variantes_por_s | heap_max_mb | erros_por_fonte | massa_versao | os_name | processadores |
|---|---|---|---|---|---|---|---|---|
| 1000 | clinvar | 0.6 | 1673 | 320 | clinvar=0 | 0.99.1-SNAPSHOT | Linux | 4 |
| 100000 | clinvar | 11.8 | 8475 | 602 | clinvar=0 | 0.99.1-SNAPSHOT | Linux | 4 |

A amostragem (leitura dos 3 milhoes de registros) levou 5-7 s a mais em cada execucao.

Meta da secao 2.5 para 10^5 variantes com ClinVar local: < 300 s e heap < 2048 MB. Com o arquivo
sintetico, atingida (11,8 s; 602 MB).

## Pendente

- Repetir as duas linhas com o ClinVar real (`massa data download clinvar`) numa maquina com rede
  e acrescenta-las aqui com a data e o modelo da maquina.
