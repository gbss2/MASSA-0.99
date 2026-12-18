package massa.prioritize.acmg;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.prioritize.MassaYaml;
import massa.prioritize.VariantView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class FrequencyRulesTest {
    static FrequencyRules rules;

    @BeforeAll static void load() throws Exception {
        rules = new FrequencyRules(FrequencyRules.Thresholds.from(MassaYaml.resource("/massa/config/default.yaml")),
                Map.of("gnomad", "4.1", "myvariant", "gnomad_genome=4.1"));
    }

    static List<Evidence> eval(Map<String, AnnotationValue> m) {
        return rules.evaluate(VariantView.of("GRCh38:1:1:A:G", "PASS", null, m), List.of());
    }

    static Map<String, AnnotationValue> af(String v) {
        return Map.of("gnomad.af", AnnotationValue.present(v), "gnomad.af_grpmax", AnnotationValue.absent());
    }

    @Test void ba1() {
        List<Evidence> l = eval(af("0.2"));
        assertThat(l).singleElement().satisfies(e -> {
            assertThat(e.code()).isEqualTo("BA1");
            assertThat(e.strength()).isEqualTo(Strength.STANDALONE);
            assertThat(e.sourceIds()).containsExactly("gnomad:4.1");
        });
    }

    @Test void bs1() {
        assertThat(eval(af("0.02"))).singleElement().satisfies(e -> {
            assertThat(e.code()).isEqualTo("BS1");
            assertThat(e.rationale()).contains("depende da doenca");
        });
    }

    @Test void pm2PorFrequenciaBaixa() {
        assertThat(eval(af("0.00005"))).singleElement().satisfies(e -> {
            assertThat(e.code()).isEqualTo("PM2");
            assertThat(e.strength()).isEqualTo(Strength.SUPPORTING);
            assertThat(e.points()).isEqualTo(1);
        });
    }

    @Test void pm2PorAusenciaNoGnomadLocal() {
        assertThat(eval(Map.of("gnomad.af", AnnotationValue.absent(), "gnomad.af_grpmax", AnnotationValue.absent())))
                .singleElement().satisfies(e -> {
                    assertThat(e.code()).isEqualTo("PM2");
                    assertThat(e.state()).isEqualTo(Evidence.State.APPLIED);
                });
    }

    @Test void naoConsultadoNaoAplicaPm2() {
        assertThat(eval(Map.of("gnomad.af", AnnotationValue.error("x")))).singleElement().satisfies(e -> {
            assertThat(e.code()).isEqualTo("PM2");
            assertThat(e.state()).isEqualTo(Evidence.State.NOT_EVALUATED);
            assertThat(e.rationale()).isEqualTo("frequencia nao consultada");
        });
    }

    @Test void intermediariaNaoGeraNada() {
        assertThat(eval(af("0.005"))).isEmpty();
    }

    @Test void myvariantQuandoGnomadNaoRodou() {
        List<Evidence> l = eval(Map.of("myvariant.gnomad_genome_af", AnnotationValue.present("0.3")));
        assertThat(l).singleElement().satisfies(e -> assertThat(e.sourceIds()).containsExactly("myvariant:gnomad_genome=4.1"));
    }
}
