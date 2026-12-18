# Fixtures do Europe PMC e do esummary do PubMed

Todos os arquivos daqui sao **sinteticos** (escritos no formato descrito na documentacao dos dois servicos,
sem acesso a rede no ambiente do M7). Os PMIDs 90000001 a 90000003 e os textos sao inventados e marcados
"Sintetico"; o 99999999 simula um PMID inexistente (campo `error`).

Pela regra 7 do roteiro, a resposta real prevalece: rode `bash scripts/fetch-europepmc-fixtures.sh` com rede
e confira em especial a sintaxe `GENE:APOE` da consulta (NV; o codigo repete com `APOE AND "Cys130Arg"` se o
servico recusar), os campos `pmid`, `abstractText`, `pubYear` e `journalInfo.journal.title`, e o campo
`error` do esummary. Os testes usam os PMIDs sinteticos; ao trocar pelas respostas reais, ajuste os PMIDs
esperados em `LiteratureAgentTest`.
