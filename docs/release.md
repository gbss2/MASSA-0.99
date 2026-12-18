# Publicação da versão 1.0.0

## Checklist de release (seção 6.5 do roteiro), conferido em 18/12/2026

| # | Item | Resultado |
|---|---|---|
| 1 | `./mvnw verify` verde | Verde no commit M8-T04. |
| 2 | Sem `printStackTrace` nem `System.out.println` fora de `massa/cli` | Nenhuma ocorrência. |
| 3 | Sem a string `"null"` em `src/main/java` | Uma ocorrência, justificada: `AnnotationValue.PLACEHOLDERS` é a lista que impede que `"null"`, `"na"` e `"."` sejam gravados como valor. |
| 4 | Sem `http://` fora de 127.0.0.1, localhost, w3.org e json-schema.org | Nenhuma ocorrência. |
| 5 | Nenhum valor de variável `MASSA_*` no repositório | Nenhum valor encontrado; nenhum `.env` versionado. |
| 6 | Benchmarks, validação e `DATA_LICENSES.md` atualizados | Documentos presentes. A rodada real de validação contra o ClinVar não foi feita, e `DATA_LICENSES.md` ainda tem linhas (NV) (H-4). |
| 7 | Nenhuma pendência crítica aberta na seção 8 | **Não atendido**: a revogação das chaves antigas (H-1) segue pendente. |

`java -jar target/massa-1.0.0.jar --version` imprime `massa 1.0.0`.

## Passos do responsável

O roteiro proíbe publicar com pendência crítica aberta. Antes da tag:

1. Revogar as chaves antigas da 0.99 (H-1).
2. Conferir as linhas (NV) de `DATA_LICENSES.md` (H-4) e os autores de `CITATION.cff` (H-7).
3. Conferir a compatibilidade da Apache-2.0 com o JADE (LGPL-2.1) embutido no JAR (ADR-15).

Depois, a partir do ramo `massa-1.0` já integrado:

```
git tag -a v1.0.0 -m "MASSA 1.0.0"
git push origin v1.0.0
```

O workflow `.github/workflows/release.yml` roda `./mvnw -q -B verify`, gera
`massa-1.0.0.jar.sha256` e anexa o JAR e a soma à release da tag. Quem baixar
confere com `sha256sum -c massa-1.0.0.jar.sha256`.
