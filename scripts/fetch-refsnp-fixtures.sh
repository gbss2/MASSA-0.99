#!/usr/bin/env bash
# Baixa as respostas reais do NCBI Variation Services para as fixtures de teste.
# Uso: bash scripts/fetch-refsnp-fixtures.sh [rsid_numerico ...]
set -euo pipefail
dir="$(cd "$(dirname "$0")/.." && pwd)/src/test/resources/fixtures/refsnp"
ids=("$@")
if [ ${#ids[@]} -eq 0 ]; then
  ids=($(ls "$dir" | sed -n 's/^\([0-9]\+\)\.json$/\1/p'))
fi
for id in "${ids[@]}"; do
  curl -sSf -A "MASSA/0.99 (+https://github.com/gbss2/MASSA-0.99)" \
    "https://api.ncbi.nlm.nih.gov/variation/v0/refsnp/$id" -o "$dir/$id.json.tmp"
  mv "$dir/$id.json.tmp" "$dir/$id.json"
  echo "rs$id ok"
  sleep 1
done
