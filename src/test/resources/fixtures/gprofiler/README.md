# Fixture do g:Profiler

profile.json e **sintetico** (escrito no formato descrito na documentacao do g:GOSt, sem acesso a
biit.cs.ut.ee no ambiente do M5; os numeros sao inventados). Pela regra 7 do roteiro, a resposta real
prevalece: rode `bash scripts/fetch-gprofiler-fixtures.sh` com rede e confira os testes, em especial o
nome do campo do universo na requisicao (`background`, nao conferido) e os campos `intersections`,
`effective_domain_size` e `p_value` da resposta.
