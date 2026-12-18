# Privacidade e dados pessoais

> Somente para pesquisa; não validado para uso diagnóstico.

Este documento descreve fatos sobre onde o MASSA guarda dados e o que ele envia para fora da máquina.
Ele não é um parecer jurídico e não afirma conformidade com nenhuma lei. Cabe à instituição que usa o
MASSA definir a base legal, o consentimento e as medidas de segurança do seu tratamento de dados.

## Enquadramento

Variantes genéticas de uma pessoa são dados pessoais e, por serem dados genéticos, dados pessoais
sensíveis na Lei Geral de Proteção de Dados (Lei 13.709/2018, art. 5º, II). O tratamento de dados
sensíveis só pode ocorrer nas hipóteses do art. 11 (por exemplo, consentimento específico e destacado, ou
realização de estudos por órgão de pesquisa, com anonimização sempre que possível). Um VCF não fica
anônimo só porque o nome do arquivo ou o ID da amostra foram trocados: o próprio conjunto de variantes
pode identificar a pessoa e seus parentes.

Recomendações, a cargo da instituição: definir e registrar a base legal e o consentimento de cada
participante; rodar o MASSA em máquina com disco cifrado (BitLocker, FileVault, LUKS) e acesso restrito;
apagar execuções que não precisam ser guardadas.

## O que fica em disco

| Onde | O que contém |
|---|---|
| `massa-data/` (ou `--data-dir`) | as bases públicas baixadas; nada sobre as amostras |
| `<out>/massa.duckdb` (ou `--db`) | caminho e SHA-256 do arquivo de entrada, configuração, variantes da entrada, genótipo da amostra escolhida (e do trio, com `--ped`), anotações, filtros, evidências, ranking, enriquecimento, cache das respostas das APIs e o registro dos agentes de IA |
| `<out>/massa.tsv`, `.jsonl`, `.vcf.gz`, `.parquet`, `.html` | as mesmas variantes, genótipos e anotações, nos formatos pedidos |
| `<work-dir>/<run_id>/` (interface web) | cópia do VCF, BED e PED enviados (em `input/`, com nomes fixos, nunca o nome original), o banco da execução, as saídas e `run.json` |
| tabela `llm_audit` do banco | data, agente, modelo, hash e tamanho do texto enviado, a resposta e, exceto na curadoria de HPO, o texto enviado ao modelo |
| saída de erro do terminal | mensagens de progresso e de falha; o MASSA não grava log em arquivo |

Nada é gravado fora dessas pastas, e nenhum dado vai para um servidor de banco de dados: o MySQL da
versão 0.99 foi removido.

## O que sai da máquina

Por padrão, nada sobre as variantes sai da máquina. Cada envio exige uma ação explícita:

| Ação | O que sai | Para onde |
|---|---|---|
| `annotate --allow-online --sources vep` (ou a caixa "online" na interface web) | cromossomo, posição e alelos de cada variante | Ensembl REST (rest.ensembl.org) |
| `annotate --allow-online --sources myvariant` | cada variante em HGVS genômico | MyVariant.info |
| `annotate --allow-online --sources clinpgx` | símbolos dos genes | ClinPGx |
| `annotate --rs` | os rsIDs da lista | NCBI Variation Services |
| `enrich --gprofiler --allow-online` | lista de genes e universo | g:Profiler |
| `llm-eval --agent literature --allow-online` e agente de literatura | gene e alteração proteica | Europe PMC e PubMed |
| agentes de IA com servidor fora de 127.0.0.1 | só o pacote que o PayloadGuard aceita (abaixo) | o servidor configurado no bloco `llm` |

Genótipos, IDs de amostra, nomes de arquivo e dados do PED não fazem parte de nenhum desses envios.
Mesmo assim, uma lista de variantes raras enviada a um serviço externo pode, em tese, contribuir para
reidentificar a pessoa; por isso o modo online é desligado por padrão e fica registrado na configuração
da execução (`allow_online`).

A interface web (`massa serve`) só escuta em 127.0.0.1, exige um token aleatório impresso no terminal,
confere os cabeçalhos Host e Origin e não carrega nada de servidores externos, salvo a visualização no
genoma quando você a habilita.

## O que o PayloadGuard bloqueia

Todo agente de IA recebe o cliente do modelo por meio do PayloadGuard, que não tem opção para ser
desligado:

- Com modelo local (127.0.0.1 ou localhost), o texto vai como está.
- Com modelo externo, só passa um pacote estruturado de uma variante por vez: gene validado no HGNC,
  HGVS c. e p., consequência, chave da variante, termos HPO validados, evidências calculadas pelo MASSA e
  trechos de literatura. Qualquer outro pedido é recusado.
- Antes de qualquer envio externo, o texto final é recusado se contiver IDs de amostra (do VCF e do PED),
  o caminho ou o nome do arquivo de entrada, CPF, endereço de e-mail ou data no formato dd/mm/aaaa.
- A curadoria de HPO, que lê texto clínico livre, e o comentário do controle de qualidade só funcionam
  com modelo local.

## Como apagar uma execução

- Na interface web: excluir a execução (rota `DELETE /api/runs/{id}`), que cancela se ainda estiver
  rodando e apaga a pasta `<work-dir>/<run_id>/`.
- Pelo CLI: apague a pasta `--out` da execução (o banco `massa.duckdb` e as saídas). Se você usou `--db`
  apontando para um banco compartilhado, apague esse arquivo ou remova as linhas do `run_id` nas tabelas.
- Cópias que você fez das saídas (TSV, HTML, planilhas) precisam ser apagadas à parte.

Apagar arquivos num disco comum pode deixar os dados recuperáveis; o disco cifrado reduz esse risco.
