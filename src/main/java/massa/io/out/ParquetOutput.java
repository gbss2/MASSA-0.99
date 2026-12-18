package massa.io.out;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Statement;
import massa.store.MassaStore;
import massa.store.RunManifest;

/** Exporta variantes e anotacoes (formato longo) em Parquet pelo proprio DuckDB, com o manifesto ao lado. */
public final class ParquetOutput {
    private ParquetOutput() {}

    public static void write(MassaStore store, String runId, Path out) throws Exception {
        StoredVariants.checkRunId(runId);
        String file = out.toAbsolutePath().toString();
        if (file.contains("'")) throw new IllegalArgumentException("caminho de saida nao pode conter aspas simples: " + file);
        String sql = "COPY (SELECT v.vkey, v.chrom, v.pos, v.ref, v.alt, v.input_id, a.source_name, a.field, a.status, a.value"
                + " FROM variant v JOIN annotation a USING (run_id, vkey) WHERE v.run_id = '" + runId + "'"
                + " ORDER BY v.vkey, a.source_name, a.field) TO '" + file + "' (FORMAT PARQUET)";
        try (Statement st = store.connection().createStatement()) {
            st.execute(sql);
        }
        Files.writeString(Path.of(file + ".manifest.json"), RunManifest.load(store, runId).toJson(), StandardCharsets.UTF_8);
    }
}
