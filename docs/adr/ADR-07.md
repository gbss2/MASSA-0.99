# ADR-07: Consequência funcional vem do Ensembl VEP

## Decisão

A consequência e o transcrito vêm do Ensembl VEP REST, em lotes de 200 variantes. Acima de 10⁴ variantes, recomenda-se rodar o VEP local e ler o campo CSQ do VCF. A escolha do transcrito prioriza MANE Select e depois o canônico.

## Alternativas

- Escrever código próprio de predição de consequência.

## Justificativa

Predição de consequência é difícil de acertar e o VEP é a referência da área. Código próprio seria uma fonte de erros sem validação.

## Consequências

- Parâmetros enviados ao VEP: `mane`, `hgvs`, `canonical` (M4-T01); GRCh37 em grch37.rest.ensembl.org.
- Regra de escolha do transcrito: MANE Select; senão o canônico que tem a consequência mais grave; senão qualquer canônico; senão o primeiro (REGRA7).
- A versão vem de `/info/data` (e<n>).
- Sem rede, o VEP fica NOT_QUERIED e as regras que dependem dele ficam sem avaliação.

## Estado

Aceita.
