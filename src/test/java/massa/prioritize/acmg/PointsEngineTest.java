package massa.prioritize.acmg;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import massa.prioritize.VariantView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PointsEngineTest {
    /** Evidencias que somam exatamente `points` (com SUPPORTING de +-1). */
    static List<Evidence> worth(int points) {
        List<Evidence> l = new ArrayList<>();
        for (int i = 0; i < Math.abs(points); i++) {
            l.add(Evidence.applied("X" + i, points > 0, Strength.SUPPORTING, "teste", List.of()));
        }
        return l;
    }

    @ParameterizedTest
    @CsvSource({"-7,Benign", "-6,Likely benign", "-1,Likely benign", "0,Uncertain significance",
            "5,Uncertain significance", "6,Likely pathogenic", "9,Likely pathogenic", "10,Pathogenic"})
    void faixas(int points, String label) {
        SuggestedClass c = PointsEngine.classify(worth(points));
        assertThat(c.points()).isEqualTo(points);
        assertThat(c.label()).isEqualTo(label);
    }

    @Test
    void ba1Domina() {
        List<Evidence> l = worth(12);
        l.add(Evidence.applied("BA1", false, Strength.STANDALONE, "freq", List.of()));
        SuggestedClass c = PointsEngine.classify(l);
        assertThat(c.label()).isEqualTo("Benign");
        assertThat(c.standaloneBenign()).isTrue();
    }

    @Test
    void sugeridaNaoPontua() {
        List<Evidence> l = List.of(Evidence.suggested("PVS1", true, Strength.VERY_STRONG, "curadoria"),
                Evidence.notEvaluated("PS3", true, Strength.STRONG, "x"));
        assertThat(PointsEngine.classify(l).points()).isZero();
    }

    @Test
    void criteriosNuncaAutomaticosEntramParaTodaVariante() {
        EvidenceRule pm2 = (v, soFar) -> List.of(Evidence.applied("PM2", true, Strength.SUPPORTING, "rara", List.of("gnomad:4.1")));
        List<Evidence> l = new PointsEngine(List.of(pm2)).evaluate(VariantView.of("GRCh38:1:1:A:G", "PASS", null, Map.of()));
        assertThat(l).extracting(Evidence::code).containsAll(PointsEngine.NEVER_AUTOMATIC).contains("PM2");
        assertThat(l).filteredOn(e -> e.code().equals("BS2")).allMatch(e -> !e.pathogenic()
                && e.state() == Evidence.State.NOT_EVALUATED);
        assertThat(PointsEngine.classify(l).points()).isEqualTo(1);
    }
}
