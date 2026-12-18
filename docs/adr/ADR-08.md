# ADR-08: Interface web local com Javalin, CLI e relatório HTML estático

## Decisão

O MASSA tem três formas de uso: o CLI (`massa`), um servidor web local com Javalin (`massa serve`, só em 127.0.0.1, com token) e um relatório HTML estático de arquivo único.

## Alternativas

- Opção A (R-19): aplicação JavaFX.
- Opção B: só web.
- Opção C: só CLI.

## Justificativa

O CLI atende uso em lote e reprodutibilidade; a web local atende quem não usa terminal sem expor dados à rede; o HTML estático pode ser arquivado e enviado sem servidor.

## Consequências

- Javalin 6.3.0 e picocli 4.7.6.
- API de execuções com ids validados, arquivos enviados com nomes fixos e paginação no DuckDB (M6-T02, M6-T04).
- A caixa "Permitir consultas online" vem desmarcada (M6-T03).
- A visualização no genoma depende do `igv.min.js`, que o usuário coloca à mão (passo humano).

## Estado

Aceita.
