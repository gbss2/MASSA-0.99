# Fixture do g:Profiler

`profile.json` e a resposta **real** do g:GOSt (consultada em 18/12/2026, versao
e114_eg62_p19) para CASQ2, CASQ1, GSTO1, DMD, GSTM2 com GO:BP, REAC e KEGG, reduzida aos 6 termos
de menor p e sem descricoes. Para atualizar: `bash scripts/fetch-gprofiler-fixtures.sh`.

Conferido na mesma data: o universo vai no campo `background` com `domain_scope: "custom"`
(com 50 genes, `effective_domain_size` = 50); `custom_bg` nao e aceito. A lista `intersections`
segue `meta.genes_metadata.query.query_1.ensgs`, nao a lista enviada.
