# ADR-04: GRCh38 por padrão; GRCh37 só quando declarado; sem liftover silencioso

## Decisão

GRCh38 é o build padrão. GRCh37 é usado só quando o usuário o declara. O MASSA não faz liftover silencioso. Uma fonte que não tem o build pedido responde NOT_QUERIED.

## Alternativas

- Detectar o build pelo cabeçalho do VCF e converter automaticamente.
- Suportar só GRCh38.

## Justificativa

Converter coordenadas sem avisar produz anotações em posições erradas sem sinal para o usuário. Muitos dados clínicos ainda estão em GRCh37, então ele continua suportado de forma explícita.

## Consequências

- `GenomeBuild` e `BuildContigs` (M1-T01).
- O VEP em GRCh37 usa `grch37.rest.ensembl.org` (M4-T01).
- Na interface web o build é obrigatório e não tem valor inicial (M6-T03).

## Estado

Aceita.
