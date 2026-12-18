#!/usr/bin/env bash
# Grava a resposta real do g:Profiler usada nos testes (substitui a fixture sintetica).
# Envia so simbolos de genes publicos de exemplo, nenhum dado de paciente.
set -euo pipefail
dir="$(cd "$(dirname "$0")/.." && pwd)/src/test/resources/fixtures/gprofiler"
curl -sSf -X POST 'https://biit.cs.ut.ee/gprofiler/api/gost/profile/' \
  -H 'Content-Type: application/json' \
  -d '{"organism":"hsapiens","query":["SNAP25","GAPDH","SYT1","STX1A"],"user_threshold":1.0,"significance_threshold_method":"fdr","no_evidences":false}' \
  -o "$dir/profile.json"
echo "ok: $dir (confira tambem o campo do universo com domain_scope=custom)"
