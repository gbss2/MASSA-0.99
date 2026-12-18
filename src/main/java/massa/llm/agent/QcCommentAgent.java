package massa.llm.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import massa.llm.GuardedLlmClient;
import massa.llm.LlmAudit;
import massa.llm.LlmRequest;
import massa.qc.QcFlags;
import massa.qc.VcfQc;

/**
 * Redige comentarios sobre os alertas de QC. O modelo recebe so metricas e alertas (sem IDs de amostra) e nao
 * calcula nada; comentario sobre alerta nao emitido ou com numero que nao esta na entrada e descartado.
 * So com modelo local, porque o pedido nao e um payload de variante que o guarda aceite para modelo externo.
 */
public final class QcCommentAgent {
    public static final String LOCAL_ONLY = "O comentario de QC so e permitido com modelo local.";
    public static final String SYSTEM = "Você comenta alertas de controle de qualidade de um arquivo de variantes. Use somente os "
            + "números do JSON de entrada; não calcule métricas novas. Escreva um comentário curto por alerta, explicando "
            + "causas prováveis e o que conferir. Responda apenas com JSON.";
    public static final String SCHEMA = "{\"type\":\"object\",\"required\":[\"comments\"],\"properties\":{\"comments\":{\"type\":\"array\","
            + "\"items\":{\"type\":\"object\",\"required\":[\"flag\",\"text\"],\"properties\":{\"flag\":{\"type\":\"string\"},"
            + "\"text\":{\"type\":\"string\",\"maxLength\":300}}}}}}";
    private static final Pattern NUMBER = Pattern.compile("(?<![A-Za-z_])-?\\d+(?:[.,]\\d+)?");
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Comentario aceito. */
    public record Comment(String flag, String text) {}

    /** Resultado; {@code discarded} conta comentarios descartados pela validacao. */
    public record Result(boolean accepted, List<Comment> comments, int discarded, String rejectReason) {}

    private final GuardedLlmClient llm;
    private final LlmAudit audit;
    private final int maxTokens;

    public QcCommentAgent(GuardedLlmClient llm, LlmAudit audit, int maxTokens) {
        this.llm = llm;
        this.audit = audit;
        this.maxTokens = maxTokens;
    }

    /** Entrada do modelo: metricas e alertas, sem identificador de amostra. */
    public static ObjectNode input(VcfQc.Metrics m, List<QcFlags.Flag> flags) {
        ObjectNode o = JSON.createObjectNode();
        ObjectNode mm = o.putObject("metrics");
        mm.put("total", m.total()).put("snvs", m.snvs()).put("indels", m.indels()).put("transitions", m.transitions())
                .put("transversions", m.transversions()).put("het", m.het()).put("hom_alt", m.homAlt())
                .put("filtered_fraction", round(m.filteredFraction())).put("rs_fraction", round(m.rsFraction()));
        if (m.titv() != null) mm.put("titv", round(m.titv()));
        if (m.hetHom() != null) mm.put("het_hom", round(m.hetHom()));
        var fl = o.putArray("flags");
        for (QcFlags.Flag f : flags) {
            fl.addObject().put("flag", f.code()).put("message", f.message()).put("value", round(f.value())).put("threshold", f.threshold());
        }
        return o;
    }

    public Result comment(String runId, VcfQc.Metrics m, List<QcFlags.Flag> flags) throws IOException, SQLException {
        if (!llm.isLocal()) throw new IllegalStateException(LOCAL_ONLY);
        if (flags.isEmpty()) return new Result(true, List.of(), 0, null);
        ObjectNode in = input(m, flags);
        LlmRequest req = new LlmRequest(SYSTEM, JSON.writeValueAsString(in), SCHEMA, maxTokens);
        LlmAudit.Outcome out = audit.complete(llm, new LlmAudit.Context("qc_comment", runId, null, true), req, QcCommentAgent::validate);
        if (!out.accepted()) return new Result(false, List.of(), 0, out.rejectReason());
        Set<String> emitted = new HashSet<>();
        flags.forEach(f -> emitted.add(f.code()));
        List<Double> known = new ArrayList<>();
        collect(in, known);
        List<Comment> ok = new ArrayList<>();
        int discarded = 0;
        for (JsonNode c : JSON.readTree(out.text()).get("comments")) {
            String flag = c.get("flag").asText();
            String text = c.get("text").asText();
            if (!emitted.contains(flag) || text.length() > 300 || !numbersKnown(text, known)) {
                discarded++;
                continue;
            }
            ok.add(new Comment(flag, text));
        }
        return new Result(true, ok, discarded, null);
    }

    static Optional<String> validate(String text) {
        JsonNode root;
        try {
            root = JSON.readTree(text);
        } catch (IOException e) {
            return Optional.of("JSON invalido");
        }
        if (root == null || !root.path("comments").isArray()) return Optional.of("sem comments");
        for (JsonNode c : root.get("comments")) {
            if (!c.path("flag").isTextual() || !c.path("text").isTextual()) return Optional.of("comentario fora do esquema");
        }
        return Optional.empty();
    }

    /** Todo numero do texto precisa existir na entrada, com tolerancia de arredondamento (aceita tambem percentual). */
    static boolean numbersKnown(String text, List<Double> known) {
        Matcher mt = NUMBER.matcher(text);
        while (mt.find()) {
            String s = mt.group().replace(',', '.');
            int dot = s.indexOf('.');
            int decimals = dot < 0 ? 0 : s.length() - dot - 1;
            double x = Double.parseDouble(s);
            double tol = 0.5 * Math.pow(10, -decimals) + 1e-9;
            boolean found = false;
            for (double k : known) {
                if (Math.abs(x - k) <= tol || Math.abs(x - k * 100) <= tol) {
                    found = true;
                    break;
                }
            }
            if (!found) return false;
        }
        return true;
    }

    private static void collect(JsonNode n, List<Double> out) {
        if (n.isNumber()) out.add(n.asDouble());
        n.forEach(c -> collect(c, out));
    }

    private static double round(double v) {
        return Math.round(v * 10_000) / 10_000.0;
    }
}
