# igv.js (passo humano pendente)

A visualizacao no genoma usa o igv.js servido daqui, nunca de CDN. O arquivo nao foi baixado
automaticamente (tarefa M6-T05 marcada [HUMANO]).

Para habilitar:
1. Baixe a versao estavel de `igv.min.js` em https://github.com/igvteam/igv.js/releases
2. Salve como `src/main/resources/massa/web/vendor/igv.min.js`
3. Salve a licenca MIT ao lado, como `igv.LICENSE.txt`
4. Recompile. O botao "Ver no genoma" aparece quando o arquivo existe e a execucao foi feita com
   consultas online, ou quando o servidor foi iniciado com `--fasta`.

Conferir tambem se o igv.js funciona com a politica de seguranca da pagina (CSP `default-src 'self'`).
