# Validação da priorização (M5-T09)

O comando `massa validate` mede quanto o score composto separa variantes rotuladas. Ele não
altera o banco: lê uma execução do `massa annotate` e recalcula os pontos e o score em memória.

## Uso

```
massa annotate --vcf conjunto.vcf.gz --sources clinvar,gnomad,revel,alphamissense --out saida
massa validate --db saida/massa.duckdb --run <run_id> --labels rotulos.tsv --spike-in --k 10
```

`rotulos.tsv` tem duas colunas separadas por tabulação: a chave da variante (`GRCh38:17:43045712:G:A`)
e o rótulo (`P`, `LP`, `B` ou `LB`). Linhas vazias ou iniciadas por `#` são ignoradas.

Saída (uma linha TSV): positivos, negativos, variantes rotuladas sem score, AUROC, AUPRC e recall@k.

## O que entra no score

- Frequência (BA1, BS1, PM2), PVS1 simplificado e PP3/BP4 (um preditor por variante).
- Score composto com os pesos de `default.yaml`; o componente de fenótipo fica de fora.
- **Nada do ClinVar**: sem resgate por ClinVar nos filtros e sem `ClinvarContextRules`, porque os
  rótulos de referência normalmente vêm do próprio ClinVar e usá-lo no score seria circular.
- Os filtros duros não são aplicados: todas as variantes rotuladas são avaliadas.

## Métricas

- **AUROC**: estatística de Mann-Whitney; empates contam 1/2.
- **AUPRC**: precisão média por limiar distinto; variantes empatadas entram juntas.
- **recall@k (spike-in)**: cada positivo é inserido sozinho num fundo formado pelas variantes não
  rotuladas e pelos negativos da mesma execução; o empate conta contra o positivo. É a fração dos
  positivos que ficaria entre as k primeiras.

Variantes sem nenhum componente de score aparecem em `sem_score` e ficam fora de AUROC e AUPRC.

## Protocolo sugerido

1. Positivos: ClinVar P/LP com ≥ 2 estrelas; negativos: B/LB com ≥ 2 estrelas, no mesmo conjunto de genes.
2. Separar por tipo (missense e LoF), porque os preditores só cobrem missense.
3. Fundo do spike-in: um exoma real anotado com as mesmas fontes.
4. Registrar as versões das fontes (`run_source`) junto com o resultado.

## Pendente

A rodada real contra o ClinVar ainda não foi feita: o ambiente onde o código foi escrito não tem as
bases instaladas. Só as métricas têm teste automático (`MetricsTest`). Os limiares de REVEL e
AlphaMissense continuam não conferidos (pendência H-3) e afetam o resultado.
