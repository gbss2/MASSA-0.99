package massa.prioritize.acmg;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.prioritize.VariantView;
import org.junit.jupiter.api.Test;

class ClinvarContextRulesTest {
    static List<Evidence> eval(ClinvarLookup lookup, String vkey, Map<String, String> present) {
        Map<String, AnnotationValue> m = new HashMap<>();
        present.forEach((k, v) -> m.put(k, AnnotationValue.present(v)));
        return new ClinvarContextRules(lookup, 2).evaluate(VariantView.of(vkey, "PASS", null, m), List.of());
    }

    static final Map<String, String> MISSENSE = Map.of("vep.consequence", "missense_variant",
            "vep.protein_pos", "130", "vep.amino_acids", "C/R");

    @Test void pm5SugeridoComOutraTrocaPatogenica() {
        ClinvarLookup l = k -> List.of(new ClinvarLookup.Neighbor("A", "G", "Pathogenic", 3),
                new ClinvarLookup.Neighbor("A", "T", "Pathogenic", 3));
        assertThat(eval(l, "GRCh38:1:1:A:G", MISSENSE)).filteredOn(e -> e.code().equals("PM5")).singleElement()
                .satisfies(e -> {
                    assertThat(e.state()).isEqualTo(Evidence.State.SUGGESTED);
                    assertThat(e.rationale()).contains("A>T");
                    assertThat(e.points()).isZero();
                });
    }

    @Test void pm5IgnoraPoucasEstrelasEBenigno() {
        ClinvarLookup l = k -> List.of(new ClinvarLookup.Neighbor("A", "T", "Pathogenic", 1),
                new ClinvarLookup.Neighbor("A", "C", "Benign", 3));
        assertThat(eval(l, "GRCh38:1:1:A:G", MISSENSE)).noneMatch(e -> e.code().equals("PM5"));
    }

    @Test void pm4EBp7PorConsequencia() {
        assertThat(eval(ClinvarLookup.NONE, "GRCh38:1:1:A:G", Map.of("vep.consequence", "inframe_deletion")))
                .anyMatch(e -> e.code().equals("PM4"));
        assertThat(eval(ClinvarLookup.NONE, "GRCh38:1:1:A:G", Map.of("vep.consequence", "synonymous_variant")))
                .anyMatch(e -> e.code().equals("BP7") && !e.pathogenic());
        assertThat(eval(ClinvarLookup.NONE, "GRCh38:1:1:A:G",
                Map.of("vep.consequence", "synonymous_variant&splice_region_variant")))
                .noneMatch(e -> e.code().equals("BP7"));
    }

    @Test void ps1SempreNaoAvaliado() {
        assertThat(eval(ClinvarLookup.NONE, "GRCh38:1:1:A:G", Map.of())).singleElement().satisfies(e -> {
            assertThat(e.code()).isEqualTo("PS1");
            assertThat(e.state()).isEqualTo(Evidence.State.NOT_EVALUATED);
        });
    }
}
