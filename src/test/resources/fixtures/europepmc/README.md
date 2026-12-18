# Fixtures do Europe PMC e do esummary do PubMed

- `search.real.json`, `esummary-42771289.real.json` e `esummary-99999999.real.json`: respostas
  **reais** (18/12/2026), gravadas por `bash scripts/fetch-europepmc-fixtures.sh` e usadas por
  `EuropePmcToolTest` para conferir os campos (`pmid`, `abstractText`, `pubYear`,
  `journalInfo.journal.title`, `error` do esummary). A resposta real mostrou que o campo de gene
  da busca e `GENE_PROTEIN:`; `GENE:` nao existe e devolvia 0 resultados.
- `search.json` e `esummary-9000000*.json`: **sinteticos**, no mesmo formato. Ficam para
  `LiteratureAgentTest`, que precisa de resumos controlados para testar as regras de citacao
  (PMID fora do conjunto, gene ausente do resumo, PMID inexistente).
