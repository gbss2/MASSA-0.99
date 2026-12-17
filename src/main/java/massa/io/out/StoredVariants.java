package massa.io.out;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import massa.core.AnnotationValue;
import massa.core.BuildContigs;
import massa.store.MassaStore;

/** Leitura ordenada (contig 1..22, X, Y, MT; posicao) das variantes de uma execucao, com as anotacoes. */
public final class StoredVariants {
    private static final Pattern RUN_ID = Pattern.compile("^[0-9a-f-]{36}$");

    private StoredVariants() {}

    /** Uma variante gravada; annotations: fonte -> campo -> valor, em ordem alfabetica. */
    public record Stored(String vkey, String chrom, int pos, String ref, String alt, String inputId, String filter,
                         Double qual, String genotype, Map<String, Map<String, AnnotationValue>> annotations) {}

    public interface Sink {
        void accept(Stored v) throws Exception;
    }

    /** Recusa run_id fora do formato UUID (ele entra em SQL montado no Parquet). */
    public static String checkRunId(String runId) {
        if (runId == null || !RUN_ID.matcher(runId).matches()) throw new IllegalArgumentException("run_id invalido: " + runId);
        return runId;
    }

    /** Pares (fonte, campo) presentes na execucao, em ordem alfabetica. */
    public static List<String[]> fields(MassaStore s, String runId) throws SQLException {
        List<String[]> out = new ArrayList<>();
        try (PreparedStatement ps = s.connection().prepareStatement(
                "SELECT DISTINCT source_name, field FROM annotation WHERE run_id = ? ORDER BY 1, 2")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(new String[] {rs.getString(1), rs.getString(2)});
            }
        }
        return out;
    }

    public static long count(MassaStore s, String runId) throws SQLException {
        try (PreparedStatement ps = s.connection().prepareStatement("SELECT count(*) FROM variant WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    /** Percorre as variantes em ordem, ate `limit` (negativo = todas), lendo o resultado em streaming. */
    public static void forEach(MassaStore s, String runId, long limit, Sink sink) throws Exception {
        String sql = "SELECT v.vkey, v.chrom, v.pos, v.ref, v.alt, v.input_id, v.filter, v.qual, v.genotype,"
                + " a.source_name, a.field, a.status, a.value"
                + " FROM (SELECT * FROM variant WHERE run_id = ? ORDER BY " + BuildContigs.sqlRank("chrom")
                + ", pos, ref, alt" + (limit >= 0 ? " LIMIT " + limit : "") + ") v"
                + " LEFT JOIN annotation a ON a.run_id = v.run_id AND a.vkey = v.vkey"
                + " ORDER BY " + BuildContigs.sqlRank("v.chrom") + ", v.pos, v.ref, v.alt, a.source_name, a.field";
        Connection c = s.connection();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                Stored cur = null;
                while (rs.next()) {
                    String vkey = rs.getString(1);
                    if (cur == null || !cur.vkey().equals(vkey)) {
                        if (cur != null) sink.accept(cur);
                        double q = rs.getDouble(8);
                        Double qual = rs.wasNull() ? null : q;
                        cur = new Stored(vkey, rs.getString(2), rs.getInt(3), rs.getString(4), rs.getString(5),
                                rs.getString(6), rs.getString(7), qual, rs.getString(9), new TreeMap<>());
                    }
                    String src = rs.getString(10);
                    if (src != null) {
                        cur.annotations().computeIfAbsent(src, k -> new TreeMap<>()).put(rs.getString(11),
                                new AnnotationValue(AnnotationValue.Status.valueOf(rs.getString(12)), rs.getString(13)));
                    }
                }
                if (cur != null) sink.accept(cur);
            }
        }
    }

    /** Valor de um campo, ou null se a variante nao tem a linha. */
    static AnnotationValue value(Stored v, String source, String field) {
        Map<String, AnnotationValue> m = v.annotations().getOrDefault(source, Map.of());
        return m.get(field);
    }

}
