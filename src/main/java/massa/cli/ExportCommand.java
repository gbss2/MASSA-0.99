package massa.cli;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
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
            for (Path p : massa.analysis.AnalysisRunner.export(store, runId, formats, out)) System.out.println(p.toAbsolutePath());
        }
        return Main.OK;
    }
}
