package massa.prioritize.acmg;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.prioritize.VariantView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class InSilicoRulesTest {
    static InSilicoRules rules;

    @BeforeAll static void load() throws Exception {
        rules = InSilicoRules.fromResource(Map.of("revel", "1.3", "cadd", "v1.7"));
    }

    static List<Evidence> eval(Map<String, String> present, List<Evidence> soFar) {
        Map<String, AnnotationValue> m = new HashMap<>();
        present.forEach((k, val) -> m.put(k, AnnotationValue.present(val)));
        return rules.evaluate(VariantView.of("GRCh38:1:1:A:G", "PASS", null, m), soFar);
    }

    @ParameterizedTest
    @CsvSource({"28.1,PP3,MODERATE", "25.3,PP3,SUPPORTING", "22.7,BP4,SUPPORTING", "17.3,BP4,MODERATE", "0.15,BP4,STRONG"})
    void limitesDoCadd(String phred, String code, Strength s) {
        assertThat(eval(Map.of("cadd.phred", phred), List.of())).singleElement().satisfies(e -> {
            assertThat(e.code()).isEqualTo(code);
            assertThat(e.strength()).isEqualTo(s);
            assertThat(e.rationale()).doesNotContain(InSilicoRules.UNVERIFIED);
            assertThat(e.sourceIds()).containsExactly("cadd:v1.7");
        });
    }

    @Test void caddNaFaixaNeutraNaoGeraEvidencia() {
        assertThat(eval(Map.of("cadd.phred", "25.2"), List.of())).isEmpty();
    }

    @Test void revelPresenteIgnoraAlphaMissense() {
        assertThat(eval(Map.of("revel.score", "0.95", "alphamissense.score", "0.05", "cadd.phred", "1"), List.of()))
                .singleElement().satisfies(e -> {
                    assertThat(e.code()).isEqualTo("PP3");
                    assertThat(e.strength()).isEqualTo(Strength.STRONG);
                    assertThat(e.rationale()).contains(InSilicoRules.UNVERIFIED);
                    assertThat(e.sourceIds()).containsExactly("revel:1.3");
                });
    }

    @Test void semRevelUsaAlphaMissenseSemSomar() {
        assertThat(eval(Map.of("alphamissense.score", "0.05", "cadd.phred", "30"), List.of()))
                .singleElement().satisfies(e -> {
                    assertThat(e.code()).isEqualTo("BP4");
                    assertThat(e.strength()).isEqualTo(Strength.MODERATE);
                });
    }

    @Test void consequenciaNaoMissenseUsaSoCadd() {
        assertThat(eval(Map.of("vep.consequence", "synonymous_variant", "revel.score", "0.95", "cadd.phred", "10"), List.of()))
                .singleElement().satisfies(e -> assertThat(e.code()).isEqualTo("BP4"));
    }

    @Test void caddPeloMyVariantQuandoNaoHaArquivoLocal() {
        assertThat(eval(Map.of("myvariant.cadd_phred", "29"), List.of())).singleElement()
                .satisfies(e -> assertThat(e.sourceIds()).containsExactly("myvariant:?"));
    }

    @Test void semPreditorPp3NaoAvaliado() {
        assertThat(eval(Map.of(), List.of())).singleElement().satisfies(e -> {
            assertThat(e.code()).isEqualTo("PP3");
            assertThat(e.state()).isEqualTo(Evidence.State.NOT_EVALUATED);
        });
    }

    @Test void comPvs1AplicadoPp3NaoAvaliado() {
        Evidence pvs1 = Evidence.applied("PVS1", true, Strength.VERY_STRONG, "lof", List.of());
        assertThat(eval(Map.of("revel.score", "0.99"), List.of(pvs1))).singleElement().satisfies(e -> {
            assertThat(e.state()).isEqualTo(Evidence.State.NOT_EVALUATED);
            assertThat(e.rationale()).contains("PVS1");
        });
    }
}
