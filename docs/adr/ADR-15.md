# ADR-15: Licença do código

## Decisão

O código do MASSA é distribuído sob a Apache License 2.0.

## Alternativas

- MIT.
- GPL-3.0.
- LGPL-2.1 (a mesma do JADE).

## Justificativa

O roteiro deixava a escolha ao responsável humano. Em 15/12/2026 o responsável delegou a escolha ("Pode definir a licença que julgar mais adequada"), e a Apache-2.0 foi adotada no commit 5f54045 por ser permissiva e ter concessão explícita de patentes.

## Consequências

- Arquivo LICENSE com a Apache-2.0.
- O JAR executável embute o JADE (LGPL-2.1). A compatibilidade dessa distribuição conjunta ainda precisa ser conferida por uma pessoa (pendência ligada a H-2).
- As licenças das bases de dados são separadas da licença do código; ver `DATA_LICENSES.md` (H-4).

## Estado

Aceita (escolha delegada pelo responsável em 15/12/2026; conferência da compatibilidade com a LGPL do JADE pendente).
