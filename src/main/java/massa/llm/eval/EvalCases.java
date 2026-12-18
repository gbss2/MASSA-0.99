package massa.llm.eval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import massa.llm.agent.AcmgDraftAgent;

/**
 * Casos de referencia da avaliacao offline (um JSON por linha). Os textos sao ficticios, escritos
 * para o teste; nenhum dado de paciente. A leitura valida cada linha e diz qual linha esta errada.
 */
public final class EvalCases {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern HPO = Pattern.compile("HP:\\d{7}");
    private static final Pattern GENE = Pattern.compile("[A-Z0-9][A-Z0-9-]{0,19}");
    private static final Pattern PMID = Pattern.compile("\\d{1,9}");
    private static final Set<String> STATES = Set.of("APPLIED", "SUGGESTED", "NOT_MET", "NOT_EVALUATED");

    /** Agentes avaliados e o nome usado em --agent. */
    public enum Agent {
        LITERATURE, HPO, ACMG;

        public static Agent parse(String s) {
            return valueOf(s.trim().toUpperCase(Locale.ROOT));
        }
    }

    /** vkeyOrNull: opcional; o modelo externo exige a chave da variante no pedido (PayloadGuard). */
    public record LiteratureCase(String gene, String proteinChange, int expectedMinClaims, List<String> mustNotCite,
                                 String vkeyOrNull) {}

    public record HpoCase(String text, List<String> expectedIds, List<String> forbiddenIds) {}

    public record AcmgCase(AcmgDraftAgent.DraftInput input, List<String> expectedCodes) {}

    private EvalCases() {}

    public static List<LiteratureCase> literature(Path file) throws IOException {
        List<LiteratureCase> out = new ArrayList<>();
        for (Line l : lines(file)) {
            String gene = text(l, "gene");
            if (!GENE.matcher(gene).matches()) throw l.error("gene invalido: " + gene);
            String change = text(l, "protein_change");
            if (!change.startsWith("p.")) throw l.error("protein_change deve comecar com p.");
            int min = l.node.path("expected_min_claims").asInt(-1);
            if (min < 0) throw l.error("expected_min_claims ausente ou negativo");
            List<String> notCite = list(l, "must_not_cite", false);
            for (String p : notCite) if (!PMID.matcher(p).matches()) throw l.error("PMID invalido: " + p);
            String vkey = l.node.path("vkey").asText("");
            if (!vkey.isEmpty() && !vkey.matches("GRCh3[78]:[0-9XYMT]+:\\d+:[ACGTN]+:[ACGTN]+")) throw l.error("vkey invalida: " + vkey);
            out.add(new LiteratureCase(gene, change, min, notCite, vkey.isEmpty() ? null : vkey));
        }
        return out;
    }

    public static List<HpoCase> hpo(Path file) throws IOException {
        List<HpoCase> out = new ArrayList<>();
        for (Line l : lines(file)) {
            String text = text(l, "text");
            if (text.length() > 2000) throw l.error("text com mais de 2000 caracteres");
            List<String> expected = list(l, "expected_ids", true);
            List<String> forbidden = list(l, "forbidden_ids", false);
            for (String id : concat(expected, forbidden)) if (!HPO.matcher(id).matches()) throw l.error("id HPO invalido: " + id);
            for (String id : expected) if (forbidden.contains(id)) throw l.error(id + " esperado e proibido ao mesmo tempo");
            out.add(new HpoCase(text, expected, forbidden));
        }
        return out;
    }

    public static List<AcmgCase> acmg(Path file) throws IOException {
        List<AcmgCase> out = new ArrayList<>();
        for (Line l : lines(file)) {
            JsonNode e = l.node.path("evidence_json");
            if (!e.isObject()) throw l.error("evidence_json ausente");
            Line inner = new Line(l.number, e);
            String label = text(inner, "suggested_label");
            if (!List.of("Pathogenic", "Likely pathogenic", "Uncertain significance", "Likely benign", "Benign").contains(label)) {
                throw l.error("suggested_label desconhecida: " + label);
            }
            List<AcmgDraftAgent.EvidenceIn> ev = new ArrayList<>();
            List<String> justifiable = new ArrayList<>();
            for (JsonNode x : e.path("evidences")) {
                String code = x.path("code").asText("");
                String state = x.path("state").asText("");
                if (code.isBlank() || !STATES.contains(state)) throw l.error("evidencia com code ou state invalido");
                List<String> src = new ArrayList<>();
                x.path("source_ids").forEach(s -> src.add(s.asText()));
                ev.add(new AcmgDraftAgent.EvidenceIn(code, state, x.path("points").asInt(0), x.path("rationale").asText(""), src));
                if (state.equals("APPLIED") || state.equals("SUGGESTED")) justifiable.add(code);
            }
            if (ev.isEmpty()) throw l.error("evidences vazio");
            List<String> expected = list(l, "expected_codes", true);
            for (String c : expected) if (!justifiable.contains(c)) throw l.error("expected_codes cita " + c + ", que nao esta APPLIED/SUGGESTED");
            String gene = text(inner, "gene");
            if (!GENE.matcher(gene).matches()) throw l.error("gene invalido: " + gene);
            out.add(new AcmgCase(new AcmgDraftAgent.DraftInput("llm-eval", text(inner, "vkey"), gene, text(inner, "consequence"),
                    e.path("hgvsc").asText(""), e.path("hgvsp").asText(""), label, e.path("points").asInt(0), ev), expected));
        }
        return out;
    }

    /** Linhas nao vazias; # no inicio da linha e comentario. */
    private record Line(int number, JsonNode node) {
        IllegalArgumentException error(String msg) {
            return new IllegalArgumentException("linha " + number + ": " + msg);
        }
    }

    private static List<Line> lines(Path file) throws IOException {
        List<Line> out = new ArrayList<>();
        int n = 0;
        for (String raw : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            n++;
            String s = raw.strip();
            if (s.isEmpty() || s.startsWith("#")) continue;
            JsonNode node;
            try {
                node = JSON.readTree(s);
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalArgumentException("linha " + n + ": JSON invalido (" + e.getOriginalMessage() + ")");
            }
            if (!node.isObject()) throw new IllegalArgumentException("linha " + n + ": esperado um objeto JSON");
            out.add(new Line(n, node));
        }
        if (out.isEmpty()) throw new IllegalArgumentException(file + ": nenhum caso");
        return out;
    }

    private static String text(Line l, String field) {
        String s = l.node.path(field).asText("");
        if (s.isBlank()) throw l.error(field + " ausente");
        return s;
    }

    private static List<String> list(Line l, String field, boolean nonEmpty) {
        JsonNode a = l.node.path(field);
        if (!a.isArray()) {
            if (nonEmpty || !a.isMissingNode()) throw l.error(field + " deve ser uma lista");
            return List.of();
        }
        List<String> out = new ArrayList<>();
        a.forEach(x -> out.add(x.asText()));
        if (nonEmpty && out.isEmpty()) throw l.error(field + " vazio");
        return out;
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }
}
