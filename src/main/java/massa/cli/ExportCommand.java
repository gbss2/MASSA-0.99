package massa.cli;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import massa.io.out.HtmlReport;
import massa.io.out.JsonlOutput;
import massa.io.out.ParquetOutput;
import massa.io.out.TsvOutput;
import massa.io.out.VcfOutput;
import massa.store.MassaStore;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** massa export --db massa.duckdb --run ID --format tsv,html --out dir: regrava as saidas de uma execucao. */
@Command(name = "export", description = "Exporta uma execucao ja gravada no DuckDB", mixinStandardHelpOptions = true)
public final class ExportCommand implements Callable<Integer> {
    @Option(names = "--db", required = true, description = "arquivo DuckDB") Path db;
    @Option(names = "--run", required = true, description = "run_id (veja 'massa runs')") String runId;
    @Option(names = "--format", split = ",", defaultValue = "tsv,html",
            description = "vcf, tsv, jsonl, parquet, html (padrao: tsv,html)") List<String> formats;
    @Option(names = "--out", required = true, description = "diretorio de saida") Path out;

    @Override
    public Integer call() throws Exception {
        if (!Files.isRegularFile(db)) throw new java.nio.file.NoSuchFileException(db.toString());
        try (MassaStore store = MassaStore.open(db)) {
            if (!RunsCommand.exists(store, runId)) throw new IllegalArgumentException("execucao nao encontrada: " + runId);
            for (Path p : write(store, runId, formats, out)) System.out.println(p.toAbsolutePath());
        }
        return Main.OK;
    }

    /** Grava cada formato em dir (massa.tsv, massa.html, ...) e devolve os caminhos. */
    static List<Path> write(MassaStore store, String runId, List<String> formats, Path dir) throws Exception {
        for (String f : formats) {
            if (!AnnotateCommand.FORMATS.contains(f.trim())) {
                throw new IllegalArgumentException("formato desconhecido: " + f + " (use vcf, tsv, jsonl, parquet, html)");
            }
        }
        Files.createDirectories(dir);
        List<Path> written = new ArrayList<>();
        for (String raw : formats) {
            String f = raw.trim();
            Path file = switch (f) {
                case "vcf" -> dir.resolve("massa.vcf.gz");
                case "tsv" -> dir.resolve("massa.tsv");
                case "jsonl" -> dir.resolve("massa.jsonl");
                case "parquet" -> dir.resolve("massa.parquet");
                default -> dir.resolve("massa.html");
            };
            switch (f) {
                case "vcf" -> VcfOutput.write(store, runId, file);
                case "tsv" -> TsvOutput.write(store, runId, file);
                case "jsonl" -> JsonlOutput.write(store, runId, file);
                case "parquet" -> ParquetOutput.write(store, runId, file);
                default -> HtmlReport.write(store, runId, file, HtmlReport.DEFAULT_MAX_ROWS);
            }
            written.add(file);
        }
        return written;
    }
}
