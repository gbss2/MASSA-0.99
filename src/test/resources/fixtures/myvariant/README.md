# Fixtures do MyVariant.info

batch.json e metadata.json sao **sinteticos** (escritos no formato da API, sem acesso a
myvariant.info no ambiente do M4; os numeros sao inventados). Pela regra 7 do roteiro, a resposta
real prevalece: rode `bash scripts/fetch-myvariant-fixtures.sh` com rede e confira os testes,
em especial os caminhos `gnomad_genome.af.af` e `src.<nome>.version`.
