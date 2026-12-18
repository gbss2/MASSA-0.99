#!/usr/bin/env bash
# Grava a resposta real do g:Profiler usada nos testes (consulta da ficha M5-T11), reduzida aos
# 6 termos de menor p e sem descricoes, para a fixture ficar pequena.
# Envia so simbolos de genes publicos de exemplo, nenhum dado de paciente.
# Conferido em 18/12/2026: o universo vai no campo "background" com domain_scope=custom
# (effective_domain_size = tamanho do universo); "custom_bg" nao e aceito.
set -euo pipefail
dir="$(cd "$(dirname "$0")/.." && pwd)/src/test/resources/fixtures/gprofiler"
curl -sSf -X POST 'https://biit.cs.ut.ee/gprofiler/api/gost/profile/' \
  -H 'Content-Type: application/json' \
  -d '{"organism":"hsapiens","query":["CASQ2","CASQ1","GSTO1","DMD","GSTM2"],"sources":["GO:BP","REAC","KEGG"],"user_threshold":1.0,"significance_threshold_method":"fdr","no_evidences":false}' \
  | jq '{result: (.result | sort_by(.p_value) | .[0:6] | map(del(.description, .parents))),
         meta: {genes_metadata: .meta.genes_metadata, version: .meta.version}}' > "$dir/profile.json"
echo "ok: $dir"
