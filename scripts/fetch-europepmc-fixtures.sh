#!/usr/bin/env bash
# Grava respostas reais do Europe PMC e do esummary do PubMed (arquivos *.real.json), usadas por
# EuropePmcToolTest para conferir os nomes dos campos. Os testes do agente seguem com as fixtures
# sinteticas (textos controlados para as regras de citacao).
# Envia so um gene e uma alteracao publicos de exemplo, nenhum dado de paciente.
set -euo pipefail
dir="$(cd "$(dirname "$0")/.." && pwd)/src/test/resources/fixtures/europepmc"
base='https://www.ebi.ac.uk/europepmc/webservices/rest/search'
# GENE_PROTEIN e o campo de gene do servico (GENE: nao existe e devolve 0 resultados)
curl -sSf "$base?query=GENE_PROTEIN%3AAPOE%20AND%20%22p.Cys130Arg%22&format=json&pageSize=3&resultType=core" \
  | jq '{version, hitCount, request: {queryString: .request.queryString}, resultList: {result: [.resultList.result[]
        | {id, source, pmid, title, pubYear, journalTitle, journalInfo: {journal: {title: .journalInfo.journal.title}}, abstractText}]}}' \
  > "$dir/search.real.json"
pmid="$(jq -r '[.resultList.result[] | select(.pmid != null) | .pmid][0] // empty' "$dir/search.real.json")"
rm -f "$dir"/esummary-*.real.json
if [ -n "$pmid" ]; then
  curl -sSf "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esummary.fcgi?db=pubmed&retmode=json&id=$pmid" -o "$dir/esummary-$pmid.real.json"
fi
curl -sSf "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esummary.fcgi?db=pubmed&retmode=json&id=99999999" -o "$dir/esummary-99999999.real.json"
echo "ok: $dir"
