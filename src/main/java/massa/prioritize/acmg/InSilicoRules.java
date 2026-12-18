package massa.prioritize.acmg;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.prioritize.MassaYaml;
import massa.prioritize.VariantView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * PP3/BP4 a partir de um unico preditor por variante (nunca soma preditores): para missense,
 * REVEL, senao AlphaMissense, senao CADD; para as demais consequencias, so CADD. am_class nunca e
 * usado: so o score contra os limiares calibrados.
 */
public final class InSilicoRules implements EvidenceRule {
    private static final Logger LOG = LoggerFactory.getLogger(InSilicoRules.class);
    public static final String RESOURCE = "/massa/config/pp3_bp4.yaml";
    static final String UNVERIFIED = "limiar nao conferido";

    record Interval(Double min, Double max, boolean minInclusive, boolean maxInclusive, String code, Strength strength) {
        boolean contains(double x) {
            if (min != null && (minInclusive ? x < min : x <= min)) return false;
            if (max != null && (maxInclusive ? x > max : x >= max)) return false;
            return true;
        }
    }

    record Predictor(String name, String source, boolean verified, List<Interval> intervals) {}

    /** Preditor, campos de onde ler o score (o primeiro presente vence). */
    private static final Map<String, List<String>> FIELDS = Map.of(
            "revel", List.of("revel.score"),
            "alphamissense", List.of("alphamissense.score"),
            "cadd", List.of("cadd.phred", "myvariant.cadd_phred"));

    private final Map<String, Predictor> predictors;
    private final Map<String, String> versions;

    InSilicoRules(Map<String, Predictor> predictors, Map<String, String> versions) {
        this.predictors = Map.copyOf(predictors);
        this.versions = Map.copyOf(versions);
        predictors.values().stream().filter(p -> !p.verified()).forEach(p ->
                LOG.warn("Limiares PP3/BP4 de {} nao conferidos na tabela original ({}); revisar antes de uso real",
                        p.name(), p.source()));
    }

    public static InSilicoRules fromResource(Map<String, String> versions) throws IOException {
        return from(MassaYaml.resource(RESOURCE), versions);
    }

    public static InSilicoRules from(Map<String, Object> root, Map<String, String> versions) {
        Map<String, Predictor> m = new LinkedHashMap<>();
        for (String name : List.of("revel", "alphamissense", "cadd")) {
            Map<String, Object> b = MassaYaml.map(root, name);
            Object src = b.get("source");
            List<Interval> iv = new ArrayList<>();
            Object raw = b.get("intervals");
            if (!(raw instanceof List<?> list)) throw new IllegalArgumentException("'" + name + ".intervals' deve ser lista no YAML");
            for (Object o : list) {
                if (!(o instanceof Map<?, ?> im)) throw new IllegalArgumentException("intervalo invalido em " + name);
                @SuppressWarnings("unchecked") Map<String, Object> i = (Map<String, Object>) im;
                iv.add(new Interval(opt(i, "min"), opt(i, "max"), MassaYaml.bool(i, "min_inclusive", true),
                        MassaYaml.bool(i, "max_inclusive", true), String.valueOf(i.get("code")),
                        Strength.valueOf(String.valueOf(i.get("strength")))));
            }
            m.put(name, new Predictor(name, src == null ? "?" : String.valueOf(src), MassaYaml.bool(b, "verified", false), iv));
        }
        return new InSilicoRules(m, versions);
    }

    private static Double opt(Map<String, Object> m, String k) {
        return m.containsKey(k) ? MassaYaml.num(m, k) : null;
    }

    /** true = consequencia conhecida e nao missense; false = missense ou desconhecida. */
    public static boolean knownNonMissense(VariantView v) {
        AnnotationValue c = v.get("vep.consequence");
        if (c.status() != AnnotationValue.Status.PRESENT) c = v.get("vep.most_severe");
        if (c.status() != AnnotationValue.Status.PRESENT) return false;
        return !c.value().contains("missense_variant");
    }

    @Override
    public List<Evidence> evaluate(VariantView v, List<Evidence> soFar) {
        boolean pvs1 = soFar.stream().anyMatch(e -> e.code().equals("PVS1") && e.state() == Evidence.State.APPLIED);
        if (pvs1) {
            return List.of(Evidence.notEvaluated("PP3", true, Strength.SUPPORTING, "nao combinar com PVS1"));
        }
        List<String> order = knownNonMissense(v) ? List.of("cadd") : List.of("revel", "alphamissense", "cadd");
        for (String name : order) {
            for (String field : FIELDS.get(name)) {
                Double x = v.number(field);
                if (x == null) continue;
                return classify(predictors.get(name), field, x);
            }
        }
        return List.of(Evidence.notEvaluated("PP3", true, Strength.SUPPORTING, "nenhum preditor disponivel"));
    }

    private List<Evidence> classify(Predictor p, String field, double x) {
        String source = field.substring(0, field.indexOf('.'));
        List<String> ids = List.of(source + ":" + versions.getOrDefault(source, "?"));
        for (Interval i : p.intervals()) {
            if (!i.contains(x)) continue;
            String why = p.name() + " " + x + " (" + p.source() + ")" + (p.verified() ? "" : "; " + UNVERIFIED);
            return List.of(Evidence.applied(i.code(), i.code().startsWith("P"), i.strength(), why, ids));
        }
        return List.of();
    }
}
