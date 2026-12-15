# Fixtures do NCBI Variation Services (refsnp)

**Atenção: as fixtures deste diretório são sintéticas.** Na execução de M1-T07 e M1-T09
o host `api.ncbi.nlm.nih.gov` estava bloqueado no ambiente de trabalho, então os arquivos
foram montados à mão no formato descrito no roteiro, com as posições conhecidas de cada
rsID. Cada arquivo traz o campo `_massa_fixture` marcando isso.

Para trocá-las pelas respostas reais (regra 7 do roteiro: a fixture real vence):

    bash scripts/fetch-refsnp-fixtures.sh

Depois rode `./mvnw -q verify`. Se algum valor esperado divergir, corrija o valor no teste
ou em `src/test/resources/regression/rs_to_key.tsv` (mudando a origem para `dbsnp-<data>`).
Em especial, o alvo da fusão de `rs538831129` aqui é fictício (`rs429358`).

## Conjunto de regressão (M1-T09)

- Linhas com origem `saida-massa` em `regression/rs_to_key.tsv`: as fixtures usam o SPDI que
  aparece na saída real do MASSA de 2018 (`docs/legacy-output/Lista_3706.txt.annotated`).
- Linhas com origem `memoria`: as fixtures foram montadas a partir do próprio valor esperado,
  então o teste ainda **não** confere nada de forma independente. Só passa a valer quando as
  fixtures reais forem baixadas; aí o teste `nenhumaOrigemMemoriaComFixturesReais` deixa de
  ser ignorado e exige que cada linha `memoria` seja conferida e passe para `dbsnp-<data>`.
