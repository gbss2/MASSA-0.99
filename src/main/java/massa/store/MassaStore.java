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
import org.duckdb.DuckDBAppender;
import org.duckdb.DuckDBConnection;

/** Armazenamento em DuckDB (arquivo unico, uma conexao de escrita). Substitui o MySQL (F-17, F-18). */
public final class MassaStore implements AutoCloseable {
    private final Connection conn;

    private MassaStore(Connection conn) {
        this.conn = conn;
    }

    public static MassaStore open(Path file) throws SQLException {
        java.util.Properties props = new java.util.Properties();
        props.setProperty("jdbc_stream_results", "true"); // saidas leem por cursor, sem materializar
        Connection c = DriverManager.getConnection("jdbc:duckdb:" + file.toAbsolutePath(), props);
        try {
            try (Statement st = c.createStatement()) {
                for (String sql : schema()) st.execute(sql);
                // tabelas de passagem para o Appender (bem mais rapido que INSERT linha a linha)
                st.execute("CREATE TABLE IF NOT EXISTS _stage_variant (seq BIGINT, run_id VARCHAR, vkey VARCHAR,"
                        + " chrom VARCHAR, pos INTEGER, ref VARCHAR, alt VARCHAR, input_id VARCHAR, filter VARCHAR,"
                        + " qual DOUBLE, genotype VARCHAR)");
                st.execute("CREATE TABLE IF NOT EXISTS _stage_annotation (seq BIGINT, run_id VARCHAR, vkey VARCHAR,"
                        + " source_name VARCHAR, field VARCHAR, status VARCHAR, value VARCHAR)");
                st.execute("CREATE TABLE IF NOT EXISTS _stage_genotype (seq BIGINT, run_id VARCHAR, vkey VARCHAR,"
                        + " sample VARCHAR, gt VARCHAR, dp INTEGER, gq INTEGER)");
                st.execute("DELETE FROM _stage_genotype");
                st.execute("DELETE FROM _stage_variant");
                st.execute("DELETE FROM _stage_annotation");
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
    public synchronized void insertVariants(String runId, List<VariantRow> rows) throws SQLException {
        if (rows.isEmpty()) return;
        try (DuckDBAppender ap = ((DuckDBConnection) conn).createAppender(DuckDBConnection.DEFAULT_SCHEMA, "_stage_variant")) {
            long seq = 0;
            for (VariantRow r : rows) {
                VariantKey k = r.key();
                ap.beginRow();
                ap.append(seq++);
                ap.append(runId);
                ap.append(k.toString());
                ap.append(k.contig());
                ap.append(k.pos());
                ap.append(k.ref());
                ap.append(k.alt());
                ap.append(r.inputId());
                ap.append(r.filter());
                if (r.qual() == null) ap.append((String) null); else ap.append(r.qual().doubleValue());
                ap.append(r.genotype());
                ap.endRow();
            }
        }
        moveFromStage("INSERT OR IGNORE INTO variant SELECT run_id, vkey, chrom, pos, ref, alt, input_id, filter, qual,"
                + " genotype FROM (SELECT DISTINCT ON (vkey) * FROM _stage_variant ORDER BY vkey, seq)",
                "_stage_variant");
        if (rows.stream().noneMatch(r -> !r.calls().isEmpty())) return;
        try (DuckDBAppender ap = ((DuckDBConnection) conn).createAppender(DuckDBConnection.DEFAULT_SCHEMA, "_stage_genotype")) {
            long seq = 0;
            for (VariantRow r : rows) {
                for (SampleCall c : r.calls()) {
                    ap.beginRow();
                    ap.append(seq++);
                    ap.append(runId);
                    ap.append(r.key().toString());
                    ap.append(c.sample());
                    ap.append(c.gt());
                    if (c.dp() == null) ap.append((String) null); else ap.append(c.dp().intValue());
                    if (c.gq() == null) ap.append((String) null); else ap.append(c.gq().intValue());
                    ap.endRow();
                }
            }
        }
        moveFromStage("INSERT OR IGNORE INTO genotype SELECT run_id, vkey, sample, gt, dp, gq FROM"
                + " (SELECT DISTINCT ON (vkey, sample) * FROM _stage_genotype ORDER BY vkey, sample, seq)", "_stage_genotype");
    }

    /** Anotacao repetida substitui a anterior (vale a ultima). value so e gravado para PRESENT. */
    public synchronized void insertAnnotations(String runId, String sourceName,
                                               Map<VariantKey, Map<String, AnnotationValue>> m) throws SQLException {
        if (m.isEmpty()) return;
        try (DuckDBAppender ap = ((DuckDBConnection) conn).createAppender(DuckDBConnection.DEFAULT_SCHEMA, "_stage_annotation")) {
            long seq = 0;
            for (var e : m.entrySet()) {
                String vkey = e.getKey().toString();
                for (var f : e.getValue().entrySet()) {
                    AnnotationValue v = f.getValue();
                    ap.beginRow();
                    ap.append(seq++);
                    ap.append(runId);
                    ap.append(vkey);
                    ap.append(sourceName);
                    ap.append(f.getKey());
                    ap.append(v.status().name());
                    // a mensagem de ERROR nao vai para a coluna value (o esquema exige NULL fora de PRESENT)
                    ap.append(v.status() == AnnotationValue.Status.PRESENT ? v.value() : null);
                    ap.endRow();
                }
            }
        }
        moveFromStage("INSERT OR REPLACE INTO annotation SELECT run_id, vkey, source_name, field, status, value"
                + " FROM (SELECT DISTINCT ON (vkey, field) * FROM _stage_annotation ORDER BY vkey, field, seq DESC)",
                "_stage_annotation");
    }

    /**
     * Apaga as linhas da execucao em `table` e grava `rows` (valores na ordem das colunas da tabela;
     * String, Integer, Long, Double, Boolean ou null). Usado pelas tabelas de priorizacao.
     */
    public synchronized void replaceRunRows(String table, String runId, List<Object[]> rows) throws SQLException {
        if (!table.matches("[a-z_]+")) throw new IllegalArgumentException("tabela invalida: " + table);
        inTransaction(() -> {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM " + table + " WHERE run_id = ?")) {
                ps.setString(1, runId);
                ps.executeUpdate();
            }
        });
        if (rows.isEmpty()) return;
        try (DuckDBAppender ap = ((DuckDBConnection) conn).createAppender(DuckDBConnection.DEFAULT_SCHEMA, table)) {
            for (Object[] r : rows) {
                ap.beginRow();
                for (Object o : r) {
                    if (o == null) ap.append((String) null);
                    else if (o instanceof String x) ap.append(x);
                    else if (o instanceof Boolean x) ap.append(x.booleanValue());
                    else if (o instanceof Integer x) ap.append(x.intValue());
                    else if (o instanceof Long x) ap.append(x.longValue());
                    else if (o instanceof Double x) ap.append(x.doubleValue());
                    else throw new IllegalArgumentException("tipo nao suportado: " + o.getClass());
                }
                ap.endRow();
            }
        }
    }

    private void moveFromStage(String insertSql, String stage) throws SQLException {
        inTransaction(() -> {
            try (Statement st = conn.createStatement()) {
                st.execute(insertSql);
                st.execute("DELETE FROM " + stage);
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

    private void inTransaction(SqlWork w) throws SQLException {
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
