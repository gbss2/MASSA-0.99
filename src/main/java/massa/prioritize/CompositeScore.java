package massa.prioritize;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import massa.prioritize.acmg.FrequencyRules;
import massa.prioritize.acmg.InSilicoRules;

/**
 * Score composto explicavel (R-15): soma ponderada de componentes em [0,1]. Componente ausente sai
 * da soma e os pesos restantes sao renormalizados; nunca se imputa zero.
 */
public final class CompositeScore {
    public static final List<String> COMPONENTS = List.of("rarity", "impact", "predictor", "acmg", "phenotype");
    private static final Map<String, Double> IMPACT = Map.of("HIGH", 1.0, "MODERATE", 0.6, "LOW", 0.2, "MODIFIER", 0.05);

    public record Component(String name, double value, double weight, double contribution) {}

    /** score null = nenhum componente disponivel. */
    public record Score(Double score, List<Component> components, List<String> missing) {}

    private final Map<String, Double> weights;

    public CompositeScore(Map<String, Double> weights) {
        for (String c : COMPONENTS) {
            if (!weights.containsKey(c)) throw new IllegalArgumentException("peso ausente: " + c);
        }
        this.weights = Map.copyOf(weights);
    }

    public static CompositeScore from(Map<String, Object> root) {
        Map<String, Object> w = MassaYaml.map(MassaYaml.map(root, "ranking"), "weights");
        Map<String, Double> m = new LinkedHashMap<>();
        for (String c : COMPONENTS) m.put(c, MassaYaml.num(w, c));
        return new CompositeScore(m);
    }

    static Double rarity(VariantView v) {
        FrequencyRules.Freq f = FrequencyRules.frequencyOf(v);
        if (f == null) return null;
        if (f.af() == null) return 1.0;
        return 1.0 - Math.min(1.0, f.af() / 0.01);
    }

    static Double impact(VariantView v) {
        if (!v.present("vep.impact")) return null;
        return IMPACT.get(v.get("vep.impact").value().trim());
    }

    /** Mesmo preditor escolhido para PP3/BP4: REVEL, AlphaMissense ou CADD/40. */
    static Double predictor(VariantView v) {
        if (!InSilicoRules.knownNonMissense(v)) {
            Double r = v.number("revel.score");
            if (r != null) return clamp(r);
            Double a = v.number("alphamissense.score");
            if (a != null) return clamp(a);
        }
        Double c = v.number("cadd.phred");
        if (c == null) c = v.number("myvariant.cadd_phred");
        return c == null ? null : Math.min(1.0, Math.max(0.0, c / 40.0));
    }

    static Double acmg(Integer points) {
        return points == null ? null : clamp((points + 8) / 20.0);
    }

    private static double clamp(double x) { return Math.max(0.0, Math.min(1.0, x)); }

    public Score compute(VariantView v, Integer acmgPoints, Double phenotype) {
        Map<String, Double> x = new LinkedHashMap<>();
        x.put("rarity", rarity(v));
        x.put("impact", impact(v));
        x.put("predictor", predictor(v));
        x.put("acmg", acmg(acmgPoints));
        x.put("phenotype", phenotype == null ? null : clamp(phenotype));
        List<String> missing = new ArrayList<>();
        double wsum = 0;
        for (String c : COMPONENTS) {
            if (x.get(c) == null) missing.add(c);
            else wsum += weights.get(c);
        }
        if (wsum <= 0) return new Score(null, List.of(), missing);
        List<Component> comps = new ArrayList<>();
        double total = 0;
        for (String c : COMPONENTS) {
            Double val = x.get(c);
            if (val == null) continue;
            double w = weights.get(c) / wsum;
            comps.add(new Component(c, val, w, w * val));
            total += w * val;
        }
        comps.sort(Comparator.comparingDouble(Component::contribution).reversed().thenComparing(Component::name));
        return new Score(total, comps, missing);
    }
}
