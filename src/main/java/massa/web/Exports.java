package massa.web;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import massa.store.MassaStore;

/** Apoio as rotas de enriquecimento e de download. */
final class Exports {
    private Exports() {}

    static String extension(String format) {
        return switch (format) {
            case "vcf" -> "vcf.gz";
            case "tsv" -> "tsv";
            case "jsonl" -> "jsonl";
            case "parquet" -> "parquet";
            case "html" -> "html";
            default -> throw new IllegalArgumentException("formato desconhecido: " + format);
        };
    }

    static String contentType(String format) {
        return switch (format) {
            case "vcf" -> "application/gzip";
            case "tsv" -> "text/tab-separated-values; charset=utf-8";
            case "jsonl" -> "application/x-ndjson";
            case "parquet" -> "application/vnd.apache.parquet";
            case "html" -> "text/html; charset=utf-8";
            default -> throw new IllegalArgumentException("formato desconhecido: " + format);
        };
    }

    /** Linhas da tabela enrichment, menor q primeiro. */
    static List<Map<String, Object>> enrichment(MassaStore store, String runId) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (PreparedStatement ps = store.connection().prepareStatement("SELECT collection, term_id, description, k, big_k, n, big_n,"
                + " ratio, p, q, genes FROM enrichment WHERE run_id = ? ORDER BY q ASC NULLS LAST, p ASC NULLS LAST, term_id")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("collection", rs.getString(1));
                    m.put("term_id", rs.getString(2));
                    m.put("description", rs.getString(3));
                    m.put("k", rs.getInt(4));
                    m.put("big_k", rs.getInt(5));
                    m.put("n", rs.getInt(6));
                    m.put("big_n", rs.getInt(7));
                    m.put("ratio", rs.getObject(8));
                    m.put("p", rs.getObject(9));
                    m.put("q", rs.getObject(10));
                    m.put("genes", rs.getString(11));
                    out.add(m);
                }
            }
        }
        return out;
    }
}
