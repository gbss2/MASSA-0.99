#!/usr/bin/env bash
# Grava a resposta real do ClinPGx usada nos testes, reduzida aos campos que o MASSA le.
# Rota descoberta no M4-T08: /v1/data/clinicalAnnotation?location.genes.symbol=<gene>&view=base
# (relatedGenes.symbol devolve 400 "No such property").
set -euo pipefail
dir="$(cd "$(dirname "$0")/.." && pwd)/src/test/resources/fixtures/clinpgx"
curl -sSf 'https://api.clinpgx.org/v1/data/clinicalAnnotation?location.genes.symbol=CYP2C19&view=base' \
  | jq '{status, data: [.data[] | {id, accessionId, levelOfEvidence: {term: .levelOfEvidence.term},
        relatedChemicals: [.relatedChemicals[]? | {id, name}],
        location: {genes: [.location.genes[]? | {id, symbol}]}}]}' > "$dir/cyp2c19.json"
echo "ok: $dir"
