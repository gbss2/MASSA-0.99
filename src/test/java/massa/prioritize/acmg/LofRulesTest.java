package massa.prioritize.acmg;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.prioritize.VariantView;
import org.junit.jupiter.api.Test;

class LofRulesTest {
    static final LofRules RULES = new LofRules();

    static Map<String, String> lof(String csq, String exon) {
        Map<String, String> m = new HashMap<>(Map.of("vep.consequence", csq, "vep.transcript", "ENST1",
                "vep.mane_select", "NM_1.1", "clingen.best_validity", "Definitive", "clingen.hi_score", "3"));
        m.put("vep.all_transcripts_json", "[{\"transcript_id\":\"ENST1\",\"exon\":\"" + exon + "\"},"
                + "{\"transcript_id\":\"ENST2\",\"exon\":\"9/9\"}]");
        return m;
    }

    static Evidence eval(Map<String, String> present) {
        Map<String, AnnotationValue> m = new HashMap<>();
        present.forEach((k, v) -> m.put(k, AnnotationValue.present(v)));
        List<Evidence> l = RULES.evaluate(VariantView.of("GRCh38:1:1:A:T", "PASS", null, m), List.of());
        return l.isEmpty() ? null : l.get(0);
    }

    @Test void pvs1AplicadoNoCasoCompleto() {
        Evidence e = eval(lof("stop_gained", "3/9"));
        assertThat(e.state()).isEqualTo(Evidence.State.APPLIED);
        assertThat(e.points()).isEqualTo(8);
    }

    @Test void semClinGenFicaSugerido() {
        Map<String, String> m = lof("frameshift_variant", "3/9");
        m.remove("clingen.best_validity");
        assertThat(eval(m)).satisfies(e -> {
            assertThat(e.state()).isEqualTo(Evidence.State.SUGGESTED);
            assertThat(e.rationale()).contains("validade gene-doenca nao disponivel");
        });
    }

    @Test void hiDiferenteDe3FicaSugerido() {
        Map<String, String> m = lof("stop_gained", "3/9");
        m.put("clingen.hi_score", "30");
        assertThat(eval(m).rationale()).contains("perda de funcao nao estabelecido");
    }

    @Test void startLostFicaSugerido() {
        assertThat(eval(lof("start_lost", "1/9")).rationale()).contains("codon de inicio");
    }

    @Test void ultimoExonFicaSugerido() {
        assertThat(eval(lof("stop_gained&NMD_transcript_variant", "9/9"))).satisfies(e -> {
            assertThat(e.state()).isEqualTo(Evidence.State.SUGGESTED);
            assertThat(e.rationale()).contains("NMD");
        });
    }

    @Test void naoLofNaoGeraNada() {
        assertThat(eval(lof("missense_variant", "3/9"))).isNull();
    }
}
