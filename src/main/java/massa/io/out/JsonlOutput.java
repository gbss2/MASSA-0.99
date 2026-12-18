package massa.io.out;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.store.MassaStore;
import massa.store.RunManifest;

/** JSON Lines: primeira linha {"manifest": ...}; depois um objeto por variante com as anotacoes. */
public final class JsonlOutput {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private JsonlOutput() {}

    public static void write(MassaStore store, String runId, Path out) throws Exception {
        RunManifest m = RunManifest.load(store, runId);
        try (BufferedWriter w = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
            ObjectNode head = MAPPER.createObjectNode();
            head.set("manifest", MAPPER.readTree(m.toJson()));
            w.write(MAPPER.writeValueAsString(head));
            w.write('\n');
            Map<String, ObjectNode> drafts = reviewedDrafts(store, runId);
            StoredVariants.forEach(store, runId, -1, v -> {
                ObjectNode o = toJson(v);
                ObjectNode d = drafts.get(v.vkey());
                if (d != null) o.set("acmg_draft", d);
                w.write(MAPPER.writeValueAsString(o));
                w.write('\n');
            });
        }
    }

    /** Rascunhos de justificativa ACMG ja revisados; os que nao passaram por revisao nunca sao exportados. */
    static Map<String, ObjectNode> reviewedDrafts(MassaStore store, String runId) throws Exception {
        Map<String, ObjectNode> out = new java.util.HashMap<>();
        try (var ps = store.connection().prepareStatement(
                "SELECT vkey, json, reviewer, reviewed_at, edited_text FROM llm_draft WHERE run_id = ? AND status = 'REVISADO'")) {
            ps.setString(1, runId);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    ObjectNode d = MAPPER.createObjectNode();
                    d.put("status", "REVISADO");
                    d.put("reviewer", rs.getString(3));
                    d.put("reviewed_at", String.valueOf(rs.getTimestamp(4).toInstant()));
                    d.set("content", MAPPER.readTree(rs.getString(2)));
                    if (rs.getString(5) != null) d.put("edited_text", rs.getString(5));
                    out.put(rs.getString(1), d);
                }
            }
        }
        return out;
    }

    /** Objeto de uma variante; campos sem valor sao omitidos (nunca null). */
    static ObjectNode toJson(StoredVariants.Stored v) {
        ObjectNode o = MAPPER.createObjectNode();
        o.put("vkey", v.vkey());
        o.put("chrom", v.chrom());
        o.put("pos", v.pos());
        o.put("ref", v.ref());
        o.put("alt", v.alt());
        if (v.inputId() != null) o.put("input_id", v.inputId());
        if (v.filter() != null) o.put("filter", v.filter());
        if (v.qual() != null) o.put("qual", v.qual());
        if (v.genotype() != null) o.put("genotype", v.genotype());
        ObjectNode ann = o.putObject("annotations");
        for (Map.Entry<String, Map<String, AnnotationValue>> s : v.annotations().entrySet()) {
            ObjectNode src = ann.putObject(s.getKey());
            for (Map.Entry<String, AnnotationValue> f : s.getValue().entrySet()) {
                ObjectNode cell = src.putObject(f.getKey());
                cell.put("status", f.getValue().status().name());
                if (f.getValue().value() != null) cell.put("value", f.getValue().value());
            }
        }
        return o;
    }
}
