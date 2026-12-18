package massa.prioritize.hpo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import massa.core.AnnotationValue;
import massa.io.out.StoredVariants;
import massa.store.MassaStore;

/**
 * Similaridade fenotipica paciente x gene (R-16): para cada termo do paciente, o maior IC do
 * ancestral comum mais informativo (Resnik, melhor par) com os termos do gene; media sobre os termos
 * do paciente, dividida pela media do IC dos proprios termos do paciente (identico = 1).
 * IC(t) = -ln(n(t)/N), n(t) = genes anotados a t ou a um descendente.
 */
public final class PhenotypeScorer {
    private final HpoOntology onto;
    private final HpoAnnotations ann;
    private final Map<String, Double> ic = new HashMap<>();
    private final Map<String, Set<String>> geneAncestors = new HashMap<>();

    public PhenotypeScorer(HpoOntology onto, HpoAnnotations ann) {
        this.onto = onto;
        this.ann = ann;
        Map<String, Integer> n = new HashMap<>();
        for (String g : ann.genes()) {
            Set<String> all = new HashSet<>();
            for (String t : ann.terms(g)) all.addAll(onto.ancestors(t));
            geneAncestors.put(g, all);
            for (String t : all) n.merge(t, 1, Integer::sum);
        }
        int total = Math.max(1, ann.genes().size());
        n.forEach((t, c) -> ic.put(t, -Math.log((double) c / total)));
        this.maxIc = -Math.log(1.0 / total);
    }

    private final double maxIc;

    /** IC do termo; termo sem gene anotado recebe o IC maximo (um gene). */
    double ic(String term) { return ic.getOrDefault(term, maxIc); }

    /** Termos do paciente resolvidos (alt_id -> primario); inexistente ou obsoleto e erro. */
    public List<String> resolve(List<String> patientTerms) {
        List<String> out = new ArrayList<>();
        for (String t : patientTerms) out.add(onto.resolve(t));
        return out;
    }

    /** Score em [0,1], ou null se o gene nao tem anotacao HPO ou o paciente nao tem termos. */
    public Double score(List<String> patientTerms, String gene) {
        Set<String> gAnc = geneAncestors.get(HpoAnnotations.key(gene));
        if (gAnc == null || gAnc.isEmpty() || patientTerms.isEmpty()) return null;
        double sum = 0;
        double norm = 0;
        for (String raw : patientTerms) {
            String p = onto.resolve(raw);
            double best = 0;
            for (String a : onto.ancestors(p)) if (gAnc.contains(a)) best = Math.max(best, ic(a));
            sum += best;
            norm += ic(p);
        }
        if (norm <= 0) return 0.0;
        return Math.min(1.0, sum / norm);
    }

    /** vkey -> score para as variantes de uma execucao, pelo gene do transcrito de referencia (vep.gene). */
    public Map<String, Double> forRun(MassaStore store, String runId, List<String> patientTerms) throws Exception {
        List<String> terms = resolve(patientTerms);
        Map<String, Double> out = new HashMap<>();
        StoredVariants.forEach(store, runId, -1, s -> {
            for (Map<String, AnnotationValue> m : s.annotations().values()) {
                AnnotationValue g = m.get("vep.gene");
                if (g == null || g.status() != AnnotationValue.Status.PRESENT) continue;
                Double sc = score(terms, g.value());
                if (sc != null) out.put(s.vkey(), sc);
            }
        });
        return out;
    }
}
