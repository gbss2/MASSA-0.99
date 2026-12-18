#!/usr/bin/env bash
# Grava respostas reais do Europe PMC e do esummary do PubMed (substituem as fixtures sinteticas).
# Envia so um gene e uma alteracao publicos de exemplo, nenhum dado de paciente.
set -euo pipefail
dir="$(cd "$(dirname "$0")/.." && pwd)/src/test/resources/fixtures/europepmc"
base='https://www.ebi.ac.uk/europepmc/webservices/rest/search'
if ! curl -sSf "$base?query=GENE%3AAPOE%20AND%20%22p.Cys130Arg%22&format=json&pageSize=10&resultType=core" -o "$dir/search.real.json"; then
  curl -sSf "$base?query=APOE%20AND%20%22Cys130Arg%22&format=json&pageSize=10&resultType=core" -o "$dir/search.real.json"
fi
pmid="$(grep -o '"pmid":"[0-9]*"' "$dir/search.real.json" | head -1 | grep -o '[0-9]*')"
if [ -n "$pmid" ]; then
  curl -sSf "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esummary.fcgi?db=pubmed&retmode=json&id=$pmid" -o "$dir/esummary-$pmid.real.json"
fi
curl -sSf "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esummary.fcgi?db=pubmed&retmode=json&id=99999999" -o "$dir/esummary-99999999.real.json"
echo "ok: $dir (compare os arquivos *.real.json com os sinteticos antes de troca-los)"
