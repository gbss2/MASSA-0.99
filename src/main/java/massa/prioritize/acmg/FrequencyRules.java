package massa.prioritize.acmg;

import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.prioritize.MassaYaml;
import massa.prioritize.VariantView;

/** BA1, BS1 e PM2 (Supporting, conforme ClinGen SVI 2020) a partir da frequencia populacional. */
public final class FrequencyRules implements EvidenceRule {
    public record Thresholds(double ba1, double bs1, double pm2) {
        public static Thresholds from(Map<String, Object> root) {
            Map<String, Object> f = MassaYaml.map(MassaYaml.map(root, "acmg"), "frequency");
            return new Thresholds(MassaYaml.num(f, "ba1"), MassaYaml.num(f, "bs1"), MassaYaml.num(f, "pm2"));
        }
    }

    /** Frequencia escolhida e de onde veio; af null = variante ausente no gnomAD local. */
    public record Freq(Double af, String sourceId) {}

    private final Thresholds t;
    private final Map<String, String> versions;

    /** versions: fonte -> versao (para sourceIds); pode vir vazio. */
    public FrequencyRules(Thresholds t, Map<String, String> versions) {
        this.t = t;
        this.versions = Map.copyOf(versions);
    }

    private String id(String source) { return source + ":" + versions.getOrDefault(source, "?"); }

    /**
     * grpmax, depois af do gnomAD local; se o gnomAD nao foi consultado, o do MyVariant. null = nada
     * respondeu. sourceId aqui e so o nome da fonte.
     */
    public static Freq frequencyOf(VariantView v) {
        AnnotationValue grp = v.get("gnomad.af_grpmax");
        AnnotationValue af = v.get("gnomad.af");
        Double x = v.number("gnomad.af_grpmax");
        if (x == null) x = v.number("gnomad.af");
        if (x != null) return new Freq(x, "gnomad");
        boolean gnomadAnswered = grp.status() == AnnotationValue.Status.ABSENT || af.status() == AnnotationValue.Status.ABSENT;
        if (gnomadAnswered) return new Freq(null, "gnomad");
        Double mv = v.number("myvariant.gnomad_genome_af");
        if (mv != null) return new Freq(mv, "myvariant");
        return null;
    }

    Freq frequency(VariantView v) {
        Freq f = frequencyOf(v);
        return f == null ? null : new Freq(f.af(), id(f.sourceId()));
    }

    @Override
    public List<Evidence> evaluate(VariantView v, List<Evidence> soFar) {
        Freq f = frequency(v);
        if (f == null) {
            return List.of(Evidence.notEvaluated("PM2", true, Strength.SUPPORTING, "frequencia nao consultada"));
        }
        List<String> src = List.of(f.sourceId());
        if (f.af() == null) {
            return List.of(Evidence.applied("PM2", true, Strength.SUPPORTING, "ausente no gnomAD", src));
        }
        double af = f.af();
        if (af >= t.ba1()) return List.of(Evidence.applied("BA1", false, Strength.STANDALONE, "frequencia " + af + " >= " + t.ba1(), src));
        if (af >= t.bs1()) {
            return List.of(Evidence.applied("BS1", false, Strength.STRONG,
                    "frequencia " + af + "; limiar generico 0,01; o limiar correto depende da doenca", src));
        }
        if (af < t.pm2()) return List.of(Evidence.applied("PM2", true, Strength.SUPPORTING, "frequencia " + af + " < " + t.pm2(), src));
        return List.of();
    }
}
