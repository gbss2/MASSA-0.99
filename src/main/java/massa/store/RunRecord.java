package massa.store;

import massa.core.GenomeBuild;

/** Dados de abertura de uma execucao. */
public record RunRecord(String massaVersion, GenomeBuild build, String inputPath,
                        String inputSha256, String configJson) {}
