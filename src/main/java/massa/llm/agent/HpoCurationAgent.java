package massa.llm.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import massa.llm.GuardedLlmClient;
import massa.llm.LlmAudit;
import massa.llm.LlmRequest;
import massa.llm.tools.HpoSearchTool;
import massa.prioritize.hpo.HpoOntology;

/**
 * Propoe termos HPO a partir de texto clinico livre. So roda com modelo local, porque o texto e clinico; o
 * texto nao e gravado na auditoria (so o hash e o tamanho). O resultado e uma proposta: o usuario confirma
 * os termos antes de usa-los em {@code --hpo}.
 */
public final class HpoCurationAgent {
    public static final String LOCAL_ONLY =
            "A curadoria de fenótipo processa texto clínico e só é permitida com modelo local.";
    public static final String SYSTEM = "Você extrai termos HPO de uma descrição clínica. Escolha apenas entre os candidatos "
            + "listados. Para cada termo, copie literalmente em evidence_span o trecho do texto que o sustenta e use "
            + "negated=true quando o texto nega o achado. Não invente termos. Responda apenas com JSON.";
    public static final String SCHEMA = "{\"type\":\"object\",\"required\":[\"terms\"],\"properties\":{\"terms\":{\"type\":\"array\","
            + "\"items\":{\"type\":\"object\",\"required\":[\"hpo_id\",\"label\",\"evidence_span\",\"negated\"],\"properties\":{"
            + "\"hpo_id\":{\"type\":\"string\"},\"label\":{\"type\":\"string\"},\"evidence_span\":{\"type\":\"string\"},"
            + "\"negated\":{\"type\":\"boolean\"}}}}}}";
    static final int MAX_CANDIDATES = 40;

    /** Termo proposto com o trecho literal que o sustenta. */
    public record Term(String hpoId, String label, String evidenceSpan) {}

    /** Proposta: termos afirmados, termos negados (nao entram na priorizacao) e quantos foram descartados. */
    public record Result(boolean accepted, List<Term> terms, List<Term> negated, int discarded, String rejectReason) {}

    private static final ObjectMapper JSON = new ObjectMapper();
    private final GuardedLlmClient llm;
    private final LlmAudit audit;
    private final HpoOntology ontology;
    private final HpoSearchTool search;
    private final int maxTokens;

    public HpoCurationAgent(GuardedLlmClient llm, LlmAudit audit, HpoOntology ontology, int maxTokens) {
        this.llm = llm;
        this.audit = audit;
        this.ontology = ontology;
        this.search = new HpoSearchTool(ontology);
        this.maxTokens = maxTokens;
    }

    public Result propose(String runIdOrNull, String clinicalText) throws IOException, SQLException {
        if (!llm.isLocal()) throw new IllegalStateException(LOCAL_ONLY);
        List<HpoSearchTool.Candidate> cands = search.candidates(clinicalText, MAX_CANDIDATES);
        if (cands.isEmpty()) return new Result(true, List.of(), List.of(), 0, null);
        Map<String, HpoSearchTool.Candidate> byId = new LinkedHashMap<>();
        StringBuilder user = new StringBuilder("Texto:\n").append(clinicalText).append("\n\nCandidatos:\n");
        for (HpoSearchTool.Candidate c : cands) {
            byId.put(c.id(), c);
            user.append(c.id()).append(' ').append(c.name()).append('\n');
        }
        LlmRequest req = new LlmRequest(SYSTEM, user.toString(), SCHEMA, maxTokens);
        LlmAudit.Outcome out = audit.complete(llm, new LlmAudit.Context("hpo", runIdOrNull, null, false), req,
                HpoCurationAgent::validate);
        if (!out.accepted()) return new Result(false, List.of(), List.of(), 0, out.rejectReason());
        String lowerText = clinicalText.toLowerCase(Locale.ROOT);
        List<Term> terms = new ArrayList<>();
        List<Term> negated = new ArrayList<>();
        int discarded = 0;
        for (JsonNode t : JSON.readTree(out.text()).get("terms")) {
            String id = t.get("hpo_id").asText().trim();
            String span = t.get("evidence_span").asText().trim();
            HpoOntology.Term ot = ontology.term(id);
            if (!byId.containsKey(id) || ot == null || ot.obsolete() || span.isEmpty()
                    || !lowerText.contains(span.toLowerCase(Locale.ROOT))) {
                discarded++;
                continue;
            }
            Term term = new Term(id, ot.name(), span);
            if (t.get("negated").asBoolean()) negated.add(term); else terms.add(term);
        }
        return new Result(true, terms, negated, discarded, null);
    }

    static Optional<String> validate(String text) {
        JsonNode root;
        try {
            root = JSON.readTree(text);
        } catch (IOException e) {
            return Optional.of("JSON invalido");
        }
        if (root == null || !root.path("terms").isArray()) return Optional.of("sem terms");
        for (JsonNode t : root.get("terms")) {
            if (!t.path("hpo_id").isTextual() || !t.path("evidence_span").isTextual() || !t.path("negated").isBoolean()) {
                return Optional.of("termo fora do esquema");
            }
        }
        return Optional.empty();
    }
}
