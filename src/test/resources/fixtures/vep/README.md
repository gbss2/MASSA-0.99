# Fixtures do VEP REST

`batch3.json` e `info.json` sao respostas **reais** de rest.ensembl.org (release 116, consultadas em
18/12/2026), gravadas por `bash scripts/fetch-vep-fixtures.sh`. As variantes sao publicas
(APOE rs429358, 1:230817770 e CFTR F508del).

A variante 1:230817770 tem dois transcritos canonicos: o de um gene vizinho (RNA5SP79, upstream)
vem antes do lncRNA em que ela e intronica. O MASSA escolhe o canonico cuja consequencia inclui a
mais grave (ver VepJson.reference).
