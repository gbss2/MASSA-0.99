# Fixtures do ClinPGx

- `cyp2c19.json`: resposta **real** de
  `https://api.clinpgx.org/v1/data/clinicalAnnotation?location.genes.symbol=CYP2C19&view=base`
  (consultada em 18/12/2026, 77 anotacoes clinicas), reduzida com `jq` aos campos que o MASSA le
  (`levelOfEvidence.term`, `relatedChemicals[].name`, `location.genes[]`). Para atualizar:
  `bash scripts/fetch-clinpgx-fixtures.sh` (os numeros do teste podem mudar).
- `empty.json`: resposta sintetica de gene sem anotacoes (`data` vazio).

Licenca dos dados do ClinPGx: CC BY-SA 4.0.
