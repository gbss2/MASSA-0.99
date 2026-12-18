package massa.qc;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Alertas deterministicos de QC; so avisam, nunca bloqueiam a analise. */
public final class QcFlags {
    /** Tipo de dado, que muda os limiares. */
    public enum DataType { WGS, WES, PANEL;
        public static DataType parse(String s) {
            return valueOf(s.trim().toUpperCase(Locale.ROOT));
        }
    }

    /** Alerta com o valor medido e o limiar. */
    public record Flag(String code, String message, double value, double threshold) {}

    private QcFlags() {}

    @SuppressWarnings("unchecked")
    public static List<Flag> evaluate(VcfQc.Metrics m, DataType type, Map<String, Object> config) {
        Map<String, Object> qc = (Map<String, Object>) config.get("qc");
        Map<String, Object> titv = (Map<String, Object>) qc.get("titv_min");
        Map<String, Object> hh = (Map<String, Object>) qc.get("het_hom");
        Map<String, Object> minVar = (Map<String, Object>) qc.get("min_variants");
        String key = type.name().toLowerCase(Locale.ROOT);
        List<Flag> out = new ArrayList<>();
        if (type != DataType.PANEL && m.titv() != null) {
            double t = num(titv.get(key));
            if (m.titv() < t) out.add(new Flag("titv_low", "Ti/Tv abaixo do esperado para " + key, m.titv(), t));
        }
        if (m.hetHom() != null) {
            double lo = num(hh.get("min")), hi = num(hh.get("max"));
            if (m.hetHom() < lo) out.add(new Flag("hethom_out", "razao het/hom-alt abaixo do intervalo", m.hetHom(), lo));
            else if (m.hetHom() > hi) out.add(new Flag("hethom_out", "razao het/hom-alt acima do intervalo", m.hetHom(), hi));
        }
        double maxF = num(qc.get("max_filtered_fraction"));
        if (m.filteredFraction() > maxF) out.add(new Flag("many_filtered", "fracao de variantes com FILTER diferente de PASS", m.filteredFraction(), maxF));
        double maxX = num(qc.get("max_male_x_het_fraction"));
        for (VcfQc.MaleX x : m.maleX()) {
            if (x.hetFraction() != null && x.hetFraction() > maxX) {
                out.add(new Flag("sex_mismatch", "individuo masculino no PED com heterozigotos em X fora das PAR", x.hetFraction(), maxX));
            }
        }
        double minV = num(minVar.get(key));
        if (m.total() < minV) out.add(new Flag("few_variants", "poucas variantes para " + key, m.total(), minV));
        return out;
    }

    private static double num(Object o) {
        return ((Number) o).doubleValue();
    }
}
