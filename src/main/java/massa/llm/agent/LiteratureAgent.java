package massa.llm.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.sql.SQLException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import massa.llm.CitationVerifier;
import massa.llm.ExternalPayload;
import massa.llm.GuardedLlmClient;
import massa.llm.LlmAudit;
import massa.llm.LlmRequest;
import massa.llm.tools.EuropePmcTool;

/**
 * Resume a literatura de uma variante com cada afirmacao ligada a PMIDs recuperados nesta chamada. Fluxo fixo,
 * sem laco de ferramentas: busca, chamada unica ao modelo, validacao, verificacao das citacoes.
 */
public final class LiteratureAgent {
    public static final String SYSTEM = "Você resume evidências de literatura sobre uma variante genética. Use SOMENTE os "
            + "resumos fornecidos. Cada afirmação deve citar um ou mais PMIDs dos resumos fornecidos. Não classifique a "
            + "variante. Se os resumos não tratam da variante, devolva claims vazio. Responda apenas com JSON.";
    public static final String SCHEMA = "{\"type\":\"object\",\"required\":[\"claims\"],\"properties\":{\"claims\":{\"type\":\"array\","
            + "\"items\":{\"type\":\"object\",\"required\":[\"text\",\"pmids\"],\"properties\":{\"text\":{\"type\":\"string\",\"maxLength\":400},"
            + "\"pmids\":{\"type\":\"array\",\"minItems\":1,\"items\":{\"type\":\"string\"}}}}}}}";
    static final int MAX_ARTICLES = 10;

    /** Estados do resultado. */
    public enum Status { NO_LITERATURE, REJECTED, DONE }

    /** Afirmacao; {@code verified=false} nao e exibida por padrao. */
    public record Claim(String text, List<String> pmids, boolean verified) {}

    /** Resultado; {@code discarded} conta afirmacoes com PMID fora do conjunto recuperado ou inexistente. */
    public record Result(Status status, List<Claim> claims, int discarded, String rejectReason) {}

    /** Variante a resumir (so campos publicos). */
    public record Query(String runId, String vkey, String gene, String hgvsc, String hgvsp, String consequence) {}

    private static final ObjectMapper JSON = new ObjectMapper();
    private final GuardedLlmClient llm;
    private final LlmAudit audit;
    private final EuropePmcTool europePmc;
    private final CitationVerifier verifier;
    private final int maxTokens;

    public LiteratureAgent(GuardedLlmClient llm, LlmAudit audit, EuropePmcTool europePmc, CitationVerifier verifier, int maxTokens) {
        this.llm = llm;
        this.audit = audit;
        this.europePmc = europePmc;
        this.verifier = verifier;
        this.maxTokens = maxTokens;
    }

    public Result run(Query q) throws IOException, SQLException {
        List<EuropePmcTool.Article> articles = europePmc.search(q.gene(), q.hgvsp(), MAX_ARTICLES);
        if (articles.isEmpty()) return new Result(Status.NO_LITERATURE, List.of(), 0, null);
        Map<String, EuropePmcTool.Article> byPmid = new LinkedHashMap<>();
        List<String> snippets = new ArrayList<>();
        for (EuropePmcTool.Article a : articles) {
            byPmid.put(a.pmid(), a);
            String s = "[PMID:" + a.pmid() + "] " + a.title() + " " + a.abstractText();
            snippets.add(s.length() > 4000 ? s.substring(0, 4000) : s);
        }
        ExternalPayload payload = new ExternalPayload(q.gene(), q.hgvsc(), q.hgvsp(), q.consequence(), q.vkey(),
                List.of(), List.of(), snippets);
        LlmRequest req = llm.isLocal()
                ? new LlmRequest(SYSTEM, JSON.writeValueAsString(payload), SCHEMA, maxTokens)
                : llm.guard().externalRequest(payload, SYSTEM, SCHEMA, maxTokens);
        LlmAudit.Outcome out = audit.complete(llm, new LlmAudit.Context("literature", q.runId(), q.vkey(), true), req,
                LiteratureAgent::validate);
        if (!out.accepted()) return new Result(Status.REJECTED, List.of(), 0, out.rejectReason());
        List<Claim> claims = new ArrayList<>();
        int discarded = 0;
        String change = EuropePmcTool.shortChange(q.hgvsp());
        for (JsonNode c : JSON.readTree(out.text()).get("claims")) {
            List<String> pmids = new ArrayList<>();
            c.get("pmids").forEach(p -> pmids.add(p.asText().replaceFirst("^PMID:", "").trim()));
            if (!byPmid.keySet().containsAll(pmids)) {
                discarded++;
                continue;
            }
            boolean allExist = true;
            boolean checked = true;
            for (String p : pmids) {
                try {
                    if (!verifier.exists(p)) allExist = false;
                } catch (IOException e) {
                    checked = false;
                }
            }
            if (!allExist) {
                discarded++;
                continue;
            }
            String text = c.get("text").asText();
            boolean supported = pmids.stream().map(byPmid::get).anyMatch(a -> mentions(a, q.gene(), change));
            claims.add(new Claim(text, List.copyOf(pmids), checked && supported));
        }
        return new Result(Status.DONE, claims, discarded, null);
    }

    /** Resposta precisa seguir o esquema; PMIDs fora do conjunto sao tratados depois, afirmacao por afirmacao. */
    static Optional<String> validate(String text) {
        JsonNode root;
        try {
            root = JSON.readTree(text);
        } catch (IOException e) {
            return Optional.of("JSON invalido");
        }
        if (root == null || !root.isObject() || !root.path("claims").isArray()) return Optional.of("sem claims");
        for (JsonNode c : root.get("claims")) {
            if (!c.path("text").isTextual() || c.get("text").asText().isBlank()) return Optional.of("claim sem text");
            if (c.get("text").asText().length() > 400) return Optional.of("text com mais de 400 caracteres");
            JsonNode p = c.path("pmids");
            if (!p.isArray() || p.isEmpty()) return Optional.of("claim sem pmids");
            for (JsonNode x : p) if (!x.isTextual() && !x.isNumber()) return Optional.of("pmid invalido");
        }
        return Optional.empty();
    }

    /** Suporte minimo: o resumo citado menciona o gene ou a alteracao proteica. */
    static boolean mentions(EuropePmcTool.Article a, String gene, String changeOrNull) {
        String hay = fold(a.title() + " " + a.abstractText());
        if (hay.matches("(?s).*(?<![a-z0-9])" + java.util.regex.Pattern.quote(fold(gene)) + "(?![a-z0-9]).*")) return true;
        return changeOrNull != null && hay.contains(fold(changeOrNull));
    }

    private static String fold(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }
}
