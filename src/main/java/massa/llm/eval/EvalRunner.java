package massa.llm.eval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import massa.llm.CitationVerifier;
import massa.llm.GuardedLlmClient;
import massa.llm.LlmAudit;
import massa.llm.LlmClient;
import massa.llm.LlmRequest;
import massa.llm.LlmResponse;
import massa.llm.PayloadGuard;
import massa.llm.agent.AcmgDraftAgent;
import massa.llm.agent.HpoCurationAgent;
import massa.llm.agent.LiteratureAgent;
import massa.llm.tools.EuropePmcTool;
import massa.prioritize.hpo.HpoOntology;

/**
 * Roda os casos de referencia de um agente duas vezes com o cliente configurado: a primeira rodada
 * da as metricas; a segunda so serve para medir determinismo (fracao de casos com respostas
 * identicas). Usa os mesmos agentes e validadores da aplicacao.
 */
public final class EvalRunner {
    /** Resultado da avaliacao de um agente. */
    public record Report(EvalCases.Agent agent, String modelId, boolean local, int cases, int accepted, int errors,
                         Map<String, String> metrics, long latencyMedianMs, long latencyP95Ms, long inputTokens,
                         long outputTokens, int calls, double identicalFraction) {
        public double acceptedFraction() { return cases == 0 ? 0 : (double) accepted / cases; }

        /** Criterio de uso do roteiro: aceitas >= 0,9 e, para HPO, precisao >= 0,8. */
        public boolean meetsCriterion() {
            if (acceptedFraction() < 0.9) return false;
            if (agent != EvalCases.Agent.HPO) return true;
            String p = metrics.get("hpo_precisao");
            return p != null && !p.equals("-") && Double.parseDouble(p) >= 0.8;
        }
    }

    /** Guarda as respostas de cada caso para medir latencia, tokens e determinismo. */
    static final class RecordingClient implements LlmClient {
        private final LlmClient delegate;
        final List<LlmResponse> all = new ArrayList<>();
        private StringBuilder current = new StringBuilder();

        RecordingClient(LlmClient delegate) { this.delegate = delegate; }

        String takeCaseTexts() {
            String s = current.toString();
            current = new StringBuilder();
            return s;
        }

        @Override
        public LlmResponse complete(LlmRequest r) throws IOException {
            LlmResponse resp = delegate.complete(r);
            all.add(resp);
            current.append(resp.text()).append('\u0000');
            return resp;
        }

        @Override public String modelId() { return delegate.modelId(); }

        @Override public boolean isLocal() { return delegate.isLocal(); }
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private final LlmClient client;
    private final LlmAudit audit;
    private final int maxTokens;

    public EvalRunner(LlmClient client, LlmAudit audit, int maxTokens) {
        this.client = client;
        this.audit = audit;
        this.maxTokens = maxTokens;
    }

    private interface CaseRun<C> {
        /** Devolve true se a resposta foi aceita; acumula as metricas em acc. */
        boolean run(C c, Map<String, double[]> acc) throws Exception;
    }

    private <C> Report evaluate(EvalCases.Agent agent, List<C> cases, RecordingClient rec, CaseRun<C> run) {
        Map<String, double[]> acc = new LinkedHashMap<>();
        int accepted = 0;
        int errors = 0;
        List<String> first = new ArrayList<>();
        for (C c : cases) {
            try {
                if (run.run(c, acc)) accepted++;
            } catch (Exception e) {
                errors++;
            }
            first.add(rec.takeCaseTexts());
        }
        List<LlmResponse> round1 = new ArrayList<>(rec.all);
        int identical = 0;
        for (int i = 0; i < cases.size(); i++) {
            try {
                run.run(cases.get(i), new LinkedHashMap<>());
            } catch (Exception e) {
                // erro na segunda rodada conta como resposta diferente
                rec.takeCaseTexts();
                continue;
            }
            if (rec.takeCaseTexts().equals(first.get(i))) identical++;
        }
        List<Long> millis = new ArrayList<>();
        long in = 0;
        long out = 0;
        for (LlmResponse r : round1) {
            millis.add(r.millis());
            in += r.inputTokens();
            out += r.outputTokens();
        }
        millis.sort(Long::compare);
        return new Report(agent, client.modelId(), client.isLocal(), cases.size(), accepted, errors, metrics(agent, acc),
                percentile(millis, 50), percentile(millis, 95), in, out, round1.size(),
                cases.isEmpty() ? 0 : (double) identical / cases.size());
    }

    /** Percentil pelo posto mais proximo; 0 sem chamadas. */
    static long percentile(List<Long> sorted, int p) {
        if (sorted.isEmpty()) return 0;
        int rank = (int) Math.ceil(p / 100.0 * sorted.size());
        return sorted.get(Math.max(0, Math.min(sorted.size(), rank) - 1));
    }

    private static void add(Map<String, double[]> acc, String key, double v) {
        acc.computeIfAbsent(key, k -> new double[1])[0] += v;
    }

    private static double get(Map<String, double[]> acc, String key) {
        double[] v = acc.get(key);
        return v == null ? 0 : v[0];
    }

    private static String ratio(double num, double den) {
        return den == 0 ? "-" : String.format(Locale.ROOT, "%.3f", num / den);
    }

    private static Map<String, String> metrics(EvalCases.Agent agent, Map<String, double[]> acc) {
        Map<String, String> m = new LinkedHashMap<>();
        switch (agent) {
            case LITERATURE -> {
                m.put("afirmacoes_com_pmid_verificado", ratio(get(acc, "verified"), get(acc, "claims") + get(acc, "discarded")));
                m.put("casos_com_minimo_de_afirmacoes", ratio(get(acc, "min_ok"), get(acc, "n")));
                m.put("citacoes_proibidas", Long.toString((long) get(acc, "forbidden")));
            }
            case HPO -> {
                m.put("hpo_precisao", ratio(get(acc, "tp"), get(acc, "proposed")));
                m.put("hpo_revocacao", ratio(get(acc, "tp"), get(acc, "expected")));
                m.put("termos_proibidos_propostos", Long.toString((long) get(acc, "forbidden")));
            }
            case ACMG -> m.put("casos_com_todos_os_codigos_justificados", ratio(get(acc, "all_codes"), get(acc, "n")));
        }
        return m;
    }

    public Report literature(List<EvalCases.LiteratureCase> cases, EuropePmcTool tool, CitationVerifier verifier) {
        RecordingClient rec = new RecordingClient(client);
        Set<String> genes = new HashSet<>();
        cases.forEach(c -> genes.add(c.gene()));
        LiteratureAgent agent = new LiteratureAgent(guarded(rec, genes), audit, tool, verifier, maxTokens);
        return evaluate(EvalCases.Agent.LITERATURE, cases, rec, (c, acc) -> {
            add(acc, "n", 1);
            LiteratureAgent.Result r = agent.run(new LiteratureAgent.Query("llm-eval", c.vkeyOrNull(), c.gene(), null, c.proteinChange(), null));
            if (r.status() == LiteratureAgent.Status.REJECTED) return false;
            int verified = 0;
            for (LiteratureAgent.Claim cl : r.claims()) {
                if (cl.verified()) verified++;
                for (String p : cl.pmids()) if (c.mustNotCite().contains(p)) add(acc, "forbidden", 1);
            }
            add(acc, "verified", verified);
            add(acc, "claims", r.claims().size());
            add(acc, "discarded", r.discarded());
            if (verified >= c.expectedMinClaims()) add(acc, "min_ok", 1);
            return true;
        });
    }

    public Report hpo(List<EvalCases.HpoCase> cases, HpoOntology ontology) {
        if (!client.isLocal()) throw new IllegalStateException(HpoCurationAgent.LOCAL_ONLY);
        RecordingClient rec = new RecordingClient(client);
        HpoCurationAgent agent = new HpoCurationAgent(guarded(rec, Set.of()), audit, ontology, maxTokens);
        return evaluate(EvalCases.Agent.HPO, cases, rec, (c, acc) -> {
            HpoCurationAgent.Result r = agent.propose("llm-eval", c.text());
            if (!r.accepted()) return false;
            Set<String> proposed = new HashSet<>();
            r.terms().forEach(t -> proposed.add(t.hpoId()));
            int tp = 0;
            for (String id : proposed) {
                if (c.expectedIds().contains(id)) tp++;
                if (c.forbiddenIds().contains(id)) add(acc, "forbidden", 1);
            }
            add(acc, "tp", tp);
            add(acc, "proposed", proposed.size());
            add(acc, "expected", c.expectedIds().size());
            return true;
        });
    }

    public Report acmg(List<EvalCases.AcmgCase> cases) {
        RecordingClient rec = new RecordingClient(client);
        Set<String> genes = new HashSet<>();
        cases.forEach(c -> genes.add(c.input().gene()));
        AcmgDraftAgent agent = new AcmgDraftAgent(guarded(rec, genes), audit, maxTokens);
        return evaluate(EvalCases.Agent.ACMG, cases, rec, (c, acc) -> {
            add(acc, "n", 1);
            AcmgDraftAgent.Result r = agent.draft(c.input());
            if (!r.accepted()) return false;
            Set<String> codes = new HashSet<>();
            for (JsonNode cr : JSON.readTree(r.json()).path("criteria")) codes.add(cr.path("code").asText());
            if (codes.containsAll(c.expectedCodes())) add(acc, "all_codes", 1);
            return true;
        });
    }

    /** Os casos sao ficticios: o guarda conhece so os genes dos casos e nenhuma amostra. */
    private static GuardedLlmClient guarded(LlmClient c, Set<String> genes) {
        return new GuardedLlmClient(c, new PayloadGuard(genes::contains, h -> false, List.of(), List.of()));
    }

    /** Secao em Markdown para acrescentar a docs/llm-eval.md. */
    public static String markdown(Report r, LocalDate date, String casesFile) {
        StringBuilder b = new StringBuilder();
        b.append("\n## ").append(r.agent().name().toLowerCase(Locale.ROOT)).append(" — ").append(date).append("\n\n");
        b.append("- Modelo: `").append(r.modelId()).append("` (").append(r.local() ? "local" : "externo").append(")\n");
        b.append("- Casos: `").append(casesFile).append("` (").append(r.cases()).append(")\n\n");
        b.append("| Metrica | Valor |\n|---|---|\n");
        b.append("| Respostas aceitas | ").append(r.accepted()).append("/").append(r.cases())
                .append(String.format(Locale.ROOT, " (%.3f)", r.acceptedFraction())).append(" |\n");
        b.append("| Erros (rede ou modelo) | ").append(r.errors()).append(" |\n");
        r.metrics().forEach((k, v) -> b.append("| ").append(k.replace('_', ' ')).append(" | ").append(v).append(" |\n"));
        b.append("| Latencia mediana / p95 (ms) | ").append(r.latencyMedianMs()).append(" / ").append(r.latencyP95Ms()).append(" |\n");
        b.append("| Tokens de entrada / saida | ").append(r.inputTokens()).append(" / ").append(r.outputTokens()).append(" |\n");
        b.append("| Chamadas ao modelo (1a rodada) | ").append(r.calls()).append(" |\n");
        b.append(String.format(Locale.ROOT, "| Respostas identicas na 2a rodada | %.3f |\n", r.identicalFraction()));
        b.append("\nCriterio de uso: ").append(r.meetsCriterion() ? "atingido" : "NAO atingido")
                .append(" (aceitas >= 0,9; para HPO, precisao >= 0,8).\n");
        return b.toString();
    }
}
