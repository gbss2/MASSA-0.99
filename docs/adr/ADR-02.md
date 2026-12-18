# ADR-02: Java 21 LTS, layout Maven padrão e pacote raiz `massa`

## Decisão

O projeto usa Java 21 LTS, o layout padrão do Maven (`src/main/java`, `src/test/java`, `src/main/resources`) e o pacote raiz `massa`. O build gera um JAR executável único.

## Alternativas

- Manter Java 8 ou Java 15.
- Migrar para Gradle.

## Justificativa

Java 21 traz records, switch com padrões e text blocks, que simplificam o modelo de dados. O layout antigo impedia o build reproduzível (F-22). O htsjdk 4.x exige Java 17 ou mais novo.

## Consequências

- pom.xml reescrito (M0-T04); versões das bibliotecas legadas mantidas onde ainda usadas; Maven Wrapper 3.9.9.
- A biblioteca jsc, sem artefato público, era instalada a partir do JAR de 2018 por `scripts/install-legacy-libs.sh` e saiu com o código legado (M2-T09).
- A checagem OWASP dependency-check não rodou porque o NVD respondeu 403 neste ambiente (M0-T05, `docs/dependency-check-M0.md`).
- JUnit 5, AssertJ e WireMock nos testes; JaCoCo para cobertura.

## Estado

Aceita.
