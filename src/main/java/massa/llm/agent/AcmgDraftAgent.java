package massa.llm.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import massa.llm.ExternalPayload;
import massa.llm.GuardedLlmClient;
import massa.llm.LlmAudit;
import massa.llm.LlmRequest;

/**
 * Redige o rascunho de justificativa ACMG a partir das evidencias ja calculadas pelo MASSA. O modelo nao
 * decide classe nem pontos; recebe um objeto so de leitura e nao tem acesso ao banco. O texto e rascunho
 * ate um revisor aprova-lo.
 */
public final class AcmgDraftAgent {
    private static final ObjectMapper JSON = new ObjectMapper();
    public static final String SYSTEM = "Você redige um rascunho de justificativa para revisão por um especialista. Use somente "
            + "as evidências do JSON de entrada. Não acrescente evidências, não altere pontos, não proponha classificação "
            + "diferente da informada. Para cada critério aplicado ou sugerido, escreva uma justificativa curta citando os "
            + "source_ids fornecidos. Responda apenas com JSON no esquema dado.";
    public static final String SCHEMA = loadSchema();
    static final List<String> LABELS = List.of("Pathogenic", "Likely pathogenic", "Uncertain significance", "Likely benign", "Benign");

    /** Evidencia de entrada, como gravada na tabela evidence. */
    public record EvidenceIn(String code, String state, int points, String rationale, List<String> sourceIds) {}

    /** Objeto de leitura com tudo o que o agente ve. */
    public record DraftInput(String runId, String vkey, String gene, String consequence, String hgvsc, String hgvsp,
                             String suggestedLabel, int points, List<EvidenceIn> evidence) {}

    /** Resultado: JSON aceito (para gravar como rascunho) ou motivo da rejeicao. */
    public record Result(boolean accepted, String json, String rejectReason) {}

    private final GuardedLlmClient llm;
    private final LlmAudit audit;
    private final int maxTokens;

    public AcmgDraftAgent(GuardedLlmClient llm, LlmAudit audit, int maxTokens) {
        this.llm = llm;
        this.audit = audit;
        this.maxTokens = maxTokens;
    }

    public Result draft(DraftInput in) throws IOException, SQLException {
        if (!LABELS.contains(in.suggestedLabel())) throw new IllegalArgumentException("classe sugerida desconhecida: " + in.suggestedLabel());
        String system = SYSTEM + "\nClasse sugerida pelo motor de regras (dado fixo, não decidir): " + in.suggestedLabel() + ".";
        LlmRequest req;
        if (llm.isLocal()) {
            ObjectNode o = JSON.createObjectNode();
            o.put("vkey", in.vkey());
            o.put("gene", in.gene());
            o.put("consequence", in.consequence());
            o.put("hgvsc", in.hgvsc());
            o.put("hgvsp", in.hgvsp());
            o.put("classe_sugerida_pelo_motor_de_regras", in.suggestedLabel());
            o.put("pontos_do_motor_de_regras", in.points());
            ArrayNode ev = o.putArray("evidences");
            for (EvidenceIn e : in.evidence()) {
                ObjectNode x = ev.addObject().put("code", e.code()).put("state", e.state()).put("points", e.points())
                        .put("rationale", e.rationale());
                e.sourceIds().forEach(x.putArray("source_ids")::add);
            }
            req = new LlmRequest(system, JSON.writeValueAsString(o), SCHEMA, maxTokens);
        } else {
            List<ExternalPayload.Evidence> ev = new ArrayList<>();
            for (EvidenceIn e : in.evidence()) {
                ev.add(new ExternalPayload.Evidence(e.code(), "state " + e.state() + "; points " + e.points() + "; "
                        + (e.rationale() == null ? "" : e.rationale()) + "; source_ids: " + String.join(",", e.sourceIds())));
            }
            ExternalPayload p = new ExternalPayload(in.gene(), in.hgvsc(), in.hgvsp(), in.consequence(), in.vkey(),
                    List.of(), ev, List.of());
            req = llm.guard().externalRequest(p, system, SCHEMA, maxTokens);
        }
        LlmAudit.Outcome out = audit.complete(llm, new LlmAudit.Context("acmg_draft", in.runId(), in.vkey(), true), req,
                text -> validate(text, in));
        return new Result(out.accepted(), out.text(), out.rejectReason());
    }

    /** Valida a resposta contra o esquema e contra a entrada; devolve o motivo da rejeicao. */
    static Optional<String> validate(String text, DraftInput in) {
        JsonNode root;
        try {
            root = JSON.readTree(text);
        } catch (IOException e) {
            return Optional.of("JSON invalido");
        }
        if (root == null || !root.isObject() || !root.path("summary").isTextual() || !root.path("criteria").isArray()) {
            return Optional.of("fora do esquema");
        }
        for (var it = root.fieldNames(); it.hasNext(); ) {
            String f = it.next();
            if (!f.equals("summary") && !f.equals("criteria")) return Optional.of("campo nao previsto: " + f);
        }
        if (root.get("summary").asText().length() > 1200) return Optional.of("summary longo demais");
        Map<String, Set<String>> allowed = new HashMap<>();
        for (EvidenceIn e : in.evidence()) {
            if ("APPLIED".equals(e.state()) || "SUGGESTED".equals(e.state())) allowed.put(e.code(), new HashSet<>(e.sourceIds()));
        }
        for (JsonNode c : root.get("criteria")) {
            if (!c.path("code").isTextual() || !c.path("justification").isTextual() || !c.path("source_ids").isArray()) {
                return Optional.of("criterio fora do esquema");
            }
            if (c.get("justification").asText().length() > 400) return Optional.of("justificativa longa demais");
            String code = c.get("code").asText();
            Set<String> ok = allowed.get(code);
            if (ok == null) return Optional.of("codigo fora das evidencias aplicadas ou sugeridas: " + code);
            for (JsonNode s : c.get("source_ids")) {
                if (!ok.contains(s.asText())) return Optional.of("source_id nao fornecido para " + code + ": " + s.asText());
            }
        }
        for (String label : labelsIn(root.get("summary").asText())) {
            if (!label.equals(in.suggestedLabel())) return Optional.of("classe diferente da informada: " + label);
        }
        return Optional.empty();
    }

    /** Rotulos de classe citados no texto (ingles ou portugues), do mais longo para o mais curto. */
    static Set<String> labelsIn(String text) {
        Map<String, String> forms = new LinkedHashMap<>();
        forms.put("likely pathogenic", "Likely pathogenic");
        forms.put("provavelmente patogenica", "Likely pathogenic");
        forms.put("uncertain significance", "Uncertain significance");
        forms.put("significado incerto", "Uncertain significance");
        forms.put("likely benign", "Likely benign");
        forms.put("provavelmente benigna", "Likely benign");
        forms.put("pathogenic", "Pathogenic");
        forms.put("patogenica", "Pathogenic");
        forms.put("benign", "Benign");
        forms.put("benigna", "Benign");
        String t = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        Set<String> found = new HashSet<>();
        for (Map.Entry<String, String> f : forms.entrySet()) {
            var m = java.util.regex.Pattern.compile("(?<![a-z])" + java.util.regex.Pattern.quote(f.getKey()) + "(?![a-z])").matcher(t);
            if (m.find()) {
                found.add(f.getValue());
                t = m.replaceAll(" ");
            }
        }
        return found;
    }

    private static String loadSchema() {
        try (InputStream s = AcmgDraftAgent.class.getResourceAsStream("/massa/llm/acmg_draft.schema.json")) {
            if (s == null) throw new IllegalStateException("acmg_draft.schema.json ausente");
            return JSON.readTree(new String(s.readAllBytes(), StandardCharsets.UTF_8)).toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
