# ADR-05: DuckDB embutido substitui o MySQL

## Decisão

O armazenamento de execuções, anotações e cache usa DuckDB embutido (um arquivo local), no lugar do MySQL.

## Alternativas

- SQLite.
- RocksDB ou MVStore.
- Manter o MySQL.

## Justificativa

O MySQL exigia um servidor instalado, credenciais no código e scripts de preparo (preclearDB). O DuckDB roda dentro do processo, é colunar (bom para filtros e exportação Parquet) e não precisa de credenciais.

## Consequências

- `MassaStore` (M2-T02); os LocalAgents, `MySQLcon` e `preclearDB` foram removidos (M2-T09).
- As conexões DuckDB não são seguras para uso concorrente sem sincronização: os métodos do `MassaStore` e as leituras e escritas do `AnnotationCache` são sincronizados (M8-T01a).
- A versão do driver é duckdb_jdbc 1.1.3.

## Estado

Aceita.
