# Fixtures do NCBI Variation Services (refsnp)

As fixtures deste diretorio sao respostas **reais** de `api.ncbi.nlm.nih.gov/variation/v0/refsnp`
(baixadas em 18/12/2026 com `bash scripts/fetch-refsnp-fixtures.sh`). Com elas, as linhas do
conjunto de regressao que vinham de memoria foram conferidas e passaram para `dbsnp-2026-12-18`.

O que a resposta real mudou nos testes: rs79776210 tem posicao no GRCh37 (o teste de "sem posicao"
tira essa posicao da resposta); rs538831129 foi fundido em rs11466445 (repeticao GGC que exige o
genoma de referencia).

Historico: no M1 o host estava bloqueado e os arquivos eram sinteticos.

## Conjunto de regressão (M1-T09)

- Linhas com origem `saida-massa` em `regression/rs_to_key.tsv`: as fixtures usam o SPDI que
  aparece na saída real do MASSA de 2018 (`docs/legacy-output/Lista_3706.txt.annotated`).
- Linhas com origem `memoria`: as fixtures foram montadas a partir do próprio valor esperado,
  então o teste ainda **não** confere nada de forma independente. Só passa a valer quando as
  fixtures reais forem baixadas; aí o teste `nenhumaOrigemMemoriaComFixturesReais` deixa de
  ser ignorado e exige que cada linha `memoria` seja conferida e passe para `dbsnp-<data>`.
