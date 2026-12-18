package massa.enrich;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class OraEngineTest {
    static final Set<String> UNIVERSE = new TreeSet<>(IntStream.rangeClosed(1, 20).mapToObj(i -> "G" + i).toList());

    static List<GeneSets.GeneSet> sets() throws Exception {
        return GeneSets.readGmt(Path.of(OraEngineTest.class.getResource("/enrich/mini.gmt").toURI()), "mini", null).sets();
    }

    @Test void hipergeometricaConferidaAMao() throws Exception {
        // N 20, K 5, n 4, k 3 -> P(X >= 3) = (C(5,3)C(15,1) + C(5,4)) / C(20,4) = 155/4845
        List<EnrichmentResult> r = new OraEngine().run(Set.of("G1", "G2", "G3", "G11"), UNIVERSE, sets());
        EnrichmentResult a = r.stream().filter(x -> x.termId().equals("SET_A")).findFirst().orElseThrow();
        assertThat(a.p()).isCloseTo(155.0 / 4845, within(1e-12));
        assertThat(List.of(a.k(), a.bigK(), a.n(), a.bigN())).containsExactly(3, 5, 4, 20);
        assertThat(a.genes()).containsExactly("G1", "G2", "G3");
        assertThat(a.ratio()).isCloseTo((3.0 / 4) / (5.0 / 20), within(1e-12));
    }

    @Test void benjaminiHochberg() {
        assertThat(OraEngine.benjaminiHochberg(new double[] {0.01, 0.02, 0.03, 0.5}))
                .containsExactly(new double[] {0.04, 0.04, 0.04, 0.5}, within(1e-12));
    }

    @Test void conjuntoForaDoTamanhoEExcluido() throws Exception {
        assertThat(new OraEngine().run(Set.of("G1"), UNIVERSE, sets())).extracting(EnrichmentResult::termId)
                .doesNotContain("SET_SMALL");
    }

    @Test void geneForaDoUniversoEIgnorado() throws Exception {
        List<EnrichmentResult> r = new OraEngine().run(Set.of("G6", "FORA", "OUTRO"), UNIVERSE, sets());
        EnrichmentResult b = r.stream().filter(x -> x.termId().equals("SET_B")).findFirst().orElseThrow();
        assertThat(b.bigK()).isEqualTo(5);
        assertThat(b.n()).isEqualTo(1);
        assertThat(b.genes()).containsExactly("G6");
    }
}
