#!/usr/bin/env bash
# Grava as respostas reais do MyVariant.info usadas nos testes (substitui as fixtures sinteticas).
set -euo pipefail
dir="$(cd "$(dirname "$0")/.." && pwd)/src/test/resources/fixtures/myvariant"
curl -sSf -X POST 'https://myvariant.info/v1/variant?assembly=hg38' \
  -d 'ids=chr19:g.44908684T>C,chr1:g.230817770G>A,chr1:g.1A>T&fields=gnomad_genome.af,gnomad_exome.af,cadd.phred,dbnsfp.cadd.phred,dbsnp.rsid,clinvar.variant_id' \
  -o "$dir/batch.json"
curl -sSf 'https://myvariant.info/v1/metadata?assembly=hg38' -o "$dir/metadata.json"
echo "ok: $dir"
