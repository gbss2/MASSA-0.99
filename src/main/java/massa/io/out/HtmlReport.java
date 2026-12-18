package massa.io.out;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import massa.core.AnnotationValue;
import massa.store.MassaStore;
import massa.store.RunManifest;

/**
 * Relatorio HTML de arquivo unico: HTML, CSS e JavaScript embutidos, sem URL externa. Os dados
 * entram como JSON no template; o JavaScript so usa textContent.
 */
public final class HtmlReport {
    public static final int DEFAULT_MAX_ROWS = 5000;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private HtmlReport() {}

    public static void write(MassaStore store, String runId, Path out, int maxRows) throws Exception {
        RunManifest m = RunManifest.load(store, runId);
        List<String[]> fields = StoredVariants.fields(store, runId);
        ObjectNode data = MAPPER.createObjectNode();
        data.put("total", StoredVariants.count(store, runId));
        ArrayNode cols = data.putArray("columns");
        for (String c : List.of("vkey", "chrom", "pos", "ref", "alt", "input_id", "filter", "qual", "genotype")) cols.add(c);
        for (String[] f : fields) cols.add(f[1].startsWith(f[0] + ".") ? f[1] : f[0] + "." + f[1]);
        counts(store, runId, data);
        ArrayNode rows = data.putArray("rows");
        StoredVariants.forEach(store, runId, Math.max(0, maxRows), v -> {
            ArrayNode r = rows.addArray();
            r.add(v.vkey()).add(v.chrom()).add(v.pos()).add(v.ref()).add(v.alt())
                    .add(TsvOutput.cell(v.inputId())).add(TsvOutput.cell(v.filter()))
                    .add(v.qual() == null ? "." : String.valueOf(v.qual())).add(TsvOutput.cell(v.genotype()));
            for (String[] f : fields) {
                AnnotationValue a = StoredVariants.value(v, f[0], f[1]);
                r.add(a == null ? "NQ" : a.render());
            }
        });
        String html = template()
                .replace("/*__MANIFEST__*/", safeJson(m.toJson()))
                .replace("/*__ROWS__*/", safeJson(MAPPER.writeValueAsString(data)))
                .replace("<!--__NOTES__-->", notes(m));
        Files.writeString(out, html, StandardCharsets.UTF_8);
    }

    private static String notes(massa.store.RunManifest m) {
        StringBuilder b = new StringBuilder();
        for (String n : LicenseNotes.of(m)) {
            b.append("<p class=\"nota\">").append(n.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")).append("</p>\n");
        }
        return b.toString();
    }

    private static void counts(MassaStore store, String runId, ObjectNode data) throws SQLException {
        ObjectNode byStatus = data.putObject("by_status");
        ObjectNode errors = data.putObject("errors_by_source");
        try (PreparedStatement ps = store.connection().prepareStatement(
                "SELECT status, count(*) FROM annotation WHERE run_id = ? GROUP BY status ORDER BY status")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) byStatus.put(rs.getString(1), rs.getLong(2));
            }
        }
        try (PreparedStatement ps = store.connection().prepareStatement(
                "SELECT s.source_name, count(a.status) FROM run_source s LEFT JOIN annotation a"
                        + " ON a.run_id = s.run_id AND a.source_name = s.source_name AND a.status = 'ERROR'"
                        + " WHERE s.run_id = ? GROUP BY s.source_name ORDER BY s.source_name")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) errors.put(rs.getString(1), rs.getLong(2));
            }
        }
    }

    /** JSON seguro dentro de <script>: '<' vira \u003c (impede </script> e <!--); U+2028/U+2029 escapados. */
    static String safeJson(String json) {
        return json.replace("<", "\\u003c").replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
    }

    private static String template() throws IOException {
        try (InputStream in = HtmlReport.class.getResourceAsStream("/massa/report/template.html")) {
            if (in == null) throw new IllegalStateException("template.html ausente do classpath");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
