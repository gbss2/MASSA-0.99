package massa.store;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import massa.core.AnnotationValue;
import massa.core.VariantKey;
import massa.source.SourceInfo;

/** Armazenamento em DuckDB (arquivo unico, uma conexao de escrita). Substitui o MySQL (F-17, F-18). */
public final class MassaStore implements AutoCloseable {
    private final Connection conn;

    private MassaStore(Connection conn) {
        this.conn = conn;
    }

    public static MassaStore open(Path file) throws SQLException {
        Connection c = DriverManager.getConnection("jdbc:duckdb:" + file.toAbsolutePath());
        try {
            try (Statement st = c.createStatement()) {
                for (String sql : schema()) st.execute(sql);
            }
            return new MassaStore(c);
        } catch (SQLException | RuntimeException e) {
            c.close();
            throw e;
        }
    }

    static List<String> schema() {
        try (InputStream in = MassaStore.class.getResourceAsStream("/massa/store/schema.sql")) {
            if (in == null) throw new IllegalStateException("schema.sql ausente do classpath");
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            StringBuilder noComments = new StringBuilder();
            for (String line : text.split("\n")) {
                int i = line.indexOf("--");
                noComments.append(i >= 0 ? line.substring(0, i) : line).append('\n');
            }
            return java.util.Arrays.stream(noComments.toString().split(";"))
                    .map(String::trim).filter(s -> !s.isEmpty()).toList();
        } catch (IOException e) {
            throw new IllegalStateException("falha ao ler schema.sql", e);
        }
    }

    public Connection connection() { return conn; }

    public String beginRun(RunRecord r) throws SQLException {
        String id = UUID.randomUUID().toString();
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO run (run_id, started_at, massa_version, genome_build, input_path, input_sha256, config_json, status)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, 'RUNNING')")) {
            ps.setString(1, id);
            ps.setTimestamp(2, Timestamp.from(Instant.now()));
            ps.setString(3, r.massaVersion());
            ps.setString(4, r.build().label());
            ps.setString(5, r.inputPath());
            ps.setString(6, r.inputSha256());
            ps.setString(7, r.configJson());
            ps.executeUpdate();
        }
        return id;
    }

    public void addSource(String runId, SourceInfo s) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT OR REPLACE INTO run_source (run_id, source_name, source_version, source_date, access_mode, license)"
                        + " VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, s.name());
            ps.setString(3, s.version());
            if (s.date() == null) ps.setNull(4, Types.DATE); else ps.setObject(4, s.date());
            ps.setString(5, s.mode().name());
            ps.setString(6, s.license());
            ps.executeUpdate();
        }
    }

    /** Variantes repetidas na mesma execucao sao ignoradas (vale a primeira). */
    public void insertVariants(String runId, List<VariantRow> rows) throws SQLException {
        inTransaction(() -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT OR IGNORE INTO variant (run_id, vkey, chrom, pos, ref, alt, input_id, filter, qual, genotype)"
                            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                for (VariantRow r : rows) {
                    VariantKey k = r.key();
                    ps.setString(1, runId);
                    ps.setString(2, k.toString());
                    ps.setString(3, k.contig());
                    ps.setInt(4, k.pos());
                    ps.setString(5, k.ref());
                    ps.setString(6, k.alt());
                    ps.setString(7, r.inputId());
                    ps.setString(8, r.filter());
                    if (r.qual() == null) ps.setNull(9, Types.DOUBLE); else ps.setDouble(9, r.qual());
                    ps.setString(10, r.genotype());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        });
    }

    public void insertAnnotations(String runId, String sourceName,
                                  Map<VariantKey, Map<String, AnnotationValue>> m) throws SQLException {
        inTransaction(() -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT OR REPLACE INTO annotation (run_id, vkey, source_name, field, status, value)"
                            + " VALUES (?, ?, ?, ?, ?, ?)")) {
                for (var e : m.entrySet()) {
                    for (var f : e.getValue().entrySet()) {
                        AnnotationValue v = f.getValue();
                        ps.setString(1, runId);
                        ps.setString(2, e.getKey().toString());
                        ps.setString(3, sourceName);
                        ps.setString(4, f.getKey());
                        ps.setString(5, v.status().name());
                        // value so e gravado para PRESENT; ERROR guarda a mensagem apenas em memoria/log
                        ps.setString(6, v.status() == AnnotationValue.Status.PRESENT ? v.value() : null);
                        ps.addBatch();
                    }
                }
                ps.executeBatch();
            }
        });
    }

    public void finishRun(String runId, String status) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE run SET status = ?, finished_at = ? WHERE run_id = ?")) {
            ps.setString(1, status);
            ps.setTimestamp(2, Timestamp.from(Instant.now()));
            ps.setString(3, runId);
            ps.executeUpdate();
        }
    }

    private interface SqlWork { void run() throws SQLException; }

    private synchronized void inTransaction(SqlWork w) throws SQLException {
        boolean auto = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            w.run();
            conn.commit();
        } catch (SQLException | RuntimeException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(auto);
        }
    }

    @Override
    public void close() throws SQLException {
        conn.close();
    }
}
