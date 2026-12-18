package massa.prioritize;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** Bloco 'filters' do YAML de configuracao. */
public record FilterConfig(boolean quality, List<String> passValues, double minQual,
                           boolean frequency, double maxAf,
                           boolean consequence, List<String> impacts, List<String> alwaysKeep,
                           boolean clinvarRescue, int minStars) {
    public FilterConfig {
        passValues = List.copyOf(passValues);
        impacts = List.copyOf(impacts);
        alwaysKeep = List.copyOf(alwaysKeep);
    }

    public static FilterConfig defaults() {
        try {
            return from(MassaYaml.resource("/massa/config/default.yaml"));
        } catch (IOException e) {
            throw new IllegalStateException("default.yaml ausente do classpath", e);
        }
    }

    public static FilterConfig from(Map<String, Object> root) {
        Map<String, Object> f = MassaYaml.map(root, "filters");
        Map<String, Object> q = MassaYaml.map(f, "quality");
        Map<String, Object> fr = MassaYaml.map(f, "frequency");
        Map<String, Object> c = MassaYaml.map(f, "consequence");
        Map<String, Object> r = MassaYaml.map(f, "clinvar_rescue");
        return new FilterConfig(MassaYaml.bool(q, "enabled", true), MassaYaml.strings(q, "pass_values"), MassaYaml.num(q, "min_qual"),
                MassaYaml.bool(fr, "enabled", true), MassaYaml.num(fr, "max_af"),
                MassaYaml.bool(c, "enabled", true), MassaYaml.strings(c, "impacts"), MassaYaml.strings(c, "always_keep"),
                MassaYaml.bool(r, "enabled", true), (int) MassaYaml.num(r, "min_stars"));
    }

    /** Copia com o resgate pelo ClinVar desligado (validacao sem circularidade, M5-T09). */
    public FilterConfig withoutClinvarRescue() {
        return new FilterConfig(quality, passValues, minQual, frequency, maxAf, consequence, impacts, alwaysKeep, false, minStars);
    }
}
