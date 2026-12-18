# Fixtures do VEP REST

batch3.json e info.json sao **sinteticos**: foram escritos a mao no formato documentado da API,
porque o ambiente onde o M4 foi feito nao tinha acesso a rest.ensembl.org. Os valores do GENEX
(1:230817770) sao inventados. Pela regra 7 do roteiro, a resposta real prevalece: rode
`bash scripts/fetch-vep-fixtures.sh` com rede, confira os testes e grave o resultado.
