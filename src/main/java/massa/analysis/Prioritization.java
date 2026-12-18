package massa.analysis;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import massa.prioritize.FilterChain;
import massa.prioritize.FilterConfig;
import massa.prioritize.MassaYaml;
import massa.prioritize.Ranker;
import massa.prioritize.CompositeScore;
import massa.prioritize.acmg.ClinvarContextRules;
import massa.prioritize.acmg.ClinvarLookup;
import massa.prioritize.acmg.EvidenceRule;
import massa.prioritize.acmg.FrequencyRules;
import massa.prioritize.acmg.InSilicoRules;
import massa.prioritize.acmg.LofRules;
import massa.prioritize.acmg.PointsEngine;
import massa.prioritize.hpo.PhenotypeScorer;
import massa.prioritize.inherit.InheritanceAnnotator;
import massa.prioritize.inherit.InheritanceRules;
import massa.prioritize.inherit.Pedigree;
import massa.source.AnnotationSource;
import massa.store.MassaStore;

/** Etapas apos a anotacao: filtros -> heranca -> evidencias -> score/ranking. */
public final class Prioritization {
    /** trioOrNull e phenotypeOrNull sao opcionais; hpoTerms vazio = sem fenotipo. */
    public record Request(Map<String, Object> config, List<AnnotationSource> sources, Pedigree.Trio trioOrNull,
                          PhenotypeScorer phenotypeOrNull, List<String> hpoTerms) {
        public Request {
            sources = List.copyOf(sources);
            hpoTerms = List.copyOf(hpoTerms);
        }
    }

    public record Summary(int passed, int ranked, int inheritanceCandidates) {}

    private Prioritization() {}

    public static Summary run(MassaStore store, String runId, Request r) throws Exception {
        FilterConfig fc = FilterConfig.from(r.config());
        new FilterChain(fc).run(store, runId);
        Set<String> passed = passedKeys(store, runId);
        Map<String, List<InheritanceAnnotator.Call>> calls = Map.of();
        if (r.trioOrNull() != null) calls = new InheritanceAnnotator(r.trioOrNull()).run(store, runId, passed);
        Map<String, String> versions = new HashMap<>();
        ClinvarLookup clinvar = ClinvarLookup.NONE;
        for (AnnotationSource s : r.sources()) {
            versions.put(s.info().name(), s.info().version());
            if (s instanceof ClinvarLookup l) clinvar = l;
        }
        List<EvidenceRule> rules = List.of(
                new FrequencyRules(FrequencyRules.Thresholds.from(r.config()), versions),
                new LofRules(),
                InSilicoRules.fromResource(versions),
                new ClinvarContextRules(clinvar, fc.minStars()),
                new InheritanceRules(calls));
        new PointsEngine(rules).run(store, runId);
        Map<String, Double> pheno = r.phenotypeOrNull() == null || r.hpoTerms().isEmpty()
                ? Map.of() : r.phenotypeOrNull().forRun(store, runId, r.hpoTerms());
        List<Ranker.Ranked> ranked = new Ranker(CompositeScore.from(r.config())).run(store, runId, pheno);
        return new Summary(passed.size(), ranked.size(), calls.size());
    }

    static Set<String> passedKeys(MassaStore store, String runId) throws java.sql.SQLException {
        Set<String> out = new HashSet<>();
        try (var ps = store.connection().prepareStatement("SELECT vkey FROM filter_result WHERE run_id = ? AND passed")) {
            ps.setString(1, runId);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) out.add(rs.getString(1));
            }
        }
        return out;
    }

    /** So para garantir que o YAML tem os blocos usados aqui (falha cedo, antes de anotar). */
    public static void check(Map<String, Object> config) {
        FilterConfig.from(config);
        FrequencyRules.Thresholds.from(config);
        MassaYaml.map(config, "ranking");
    }
}
