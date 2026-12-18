package massa.cli;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.concurrent.Callable;
import massa.store.MassaStore;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** massa runs --db massa.duckdb: lista as execucoes (TSV no stdout, mais recente primeiro). */
@Command(name = "runs", description = "Lista as execucoes gravadas no DuckDB", mixinStandardHelpOptions = true)
public final class RunsCommand implements Callable<Integer> {
    @Option(names = "--db", required = true, description = "arquivo DuckDB") Path db;

    @Override
    public Integer call() throws Exception {
        if (!Files.isRegularFile(db)) throw new java.nio.file.NoSuchFileException(db.toString());
        try (MassaStore store = MassaStore.open(db);
             var st = store.connection().createStatement();
             var rs = st.executeQuery("SELECT r.run_id, r.started_at, r.status, r.genome_build, r.input_path,"
                     + " (SELECT count(*) FROM variant v WHERE v.run_id = r.run_id) FROM run r ORDER BY r.started_at DESC")) {
            System.out.println("run_id\tstarted_at\tstatus\tbuild\tvariants\tinput");
            while (rs.next()) {
                System.out.println(rs.getString(1) + "\t" + rs.getTimestamp(2).toInstant() + "\t" + rs.getString(3) + "\t"
                        + rs.getString(4) + "\t" + rs.getLong(6) + "\t" + rs.getString(5));
            }
        }
        return Main.OK;
    }

    static boolean exists(MassaStore store, String runId) throws SQLException {
        try (var ps = store.connection().prepareStatement("SELECT 1 FROM run WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (var rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }
}
