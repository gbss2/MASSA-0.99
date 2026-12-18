package massa.source.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;

/** Leitura de um item da resposta do VEP REST: escolha do transcrito de referencia e campos. */
final class VepJson {
    static final List<String> FIELDS = List.of("vep.most_severe", "vep.gene", "vep.gene_id", "vep.transcript",
            "vep.mane_select", "vep.consequence", "vep.impact", "vep.hgvsc", "vep.hgvsp", "vep.protein_pos",
            "vep.amino_acids", "vep.all_transcripts_json");

    private VepJson() {}

    /** Primeiro com mane_select nao vazio; senao o primeiro com canonical == 1; senao o primeiro. */
    static JsonNode reference(JsonNode transcripts) {
        if (transcripts == null || !transcripts.isArray() || transcripts.isEmpty()) return null;
        for (JsonNode t : transcripts) if (!text(t, "mane_select").isEmpty()) return t;
        for (JsonNode t : transcripts) if (t.path("canonical").asInt(0) == 1) return t;
        return transcripts.get(0);
    }

    static Map<String, AnnotationValue> fields(JsonNode item) {
        Map<String, AnnotationValue> m = new LinkedHashMap<>();
        m.put("vep.most_severe", value(text(item, "most_severe_consequence")));
        JsonNode all = item.get("transcript_consequences");
        JsonNode t = reference(all);
        if (t == null) {
            for (String f : FIELDS) m.putIfAbsent(f, AnnotationValue.absent());
            return m;
        }
        m.put("vep.gene", value(text(t, "gene_symbol")));
        m.put("vep.gene_id", value(text(t, "gene_id")));
        m.put("vep.transcript", value(text(t, "transcript_id")));
        m.put("vep.mane_select", value(text(t, "mane_select")));
        List<String> terms = new ArrayList<>();
        for (JsonNode c : t.path("consequence_terms")) terms.add(c.asText());
        m.put("vep.consequence", value(String.join("&", terms)));
        m.put("vep.impact", value(text(t, "impact")));
        m.put("vep.hgvsc", value(text(t, "hgvsc")));
        m.put("vep.hgvsp", value(text(t, "hgvsp")));
        m.put("vep.protein_pos", value(text(t, "protein_start")));
        m.put("vep.amino_acids", value(text(t, "amino_acids")));
        m.put("vep.all_transcripts_json", value(all.toString()));
        return m;
    }

    static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? "" : v.asText();
    }

    private static AnnotationValue value(String s) {
        return s == null || s.isEmpty() || s.equals("-") ? AnnotationValue.absent() : AnnotationValue.present(s);
    }
}
