#!/usr/bin/env bash
# Grava as respostas reais do Ensembl VEP REST usadas nos testes (substitui as fixtures sinteticas).
set -euo pipefail
dir="$(cd "$(dirname "$0")/.." && pwd)/src/test/resources/fixtures/vep"
curl -sSf -X POST https://rest.ensembl.org/vep/homo_sapiens/region \
  -H 'Content-Type: application/json' -H 'Accept: application/json' \
  -d '{"variants":["19 44908684 . T C . . .","1 230817770 . G A . . .","7 117559590 . ATCT A . . ."],"mane":1,"hgvs":1,"canonical":1}' \
  -o "$dir/batch3.json"
curl -sSf 'https://rest.ensembl.org/info/data?content-type=application/json' -o "$dir/info.json"
echo "ok: $dir"
