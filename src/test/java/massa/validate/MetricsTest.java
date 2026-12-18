package massa.validate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.Test;

class MetricsTest {
    static Metrics.Scored p(double s) { return new Metrics.Scored(s, true); }
    static Metrics.Scored n(double s) { return new Metrics.Scored(s, false); }

    @Test void separacaoPerfeitaDaUm() {
        List<Metrics.Scored> d = List.of(p(0.9), p(0.8), n(0.3), n(0.1));
        assertThat(Metrics.auroc(d)).isEqualTo(1.0);
        assertThat(Metrics.auprc(d)).isEqualTo(1.0);
    }

    @Test void ordemInvertidaDaZeroNoAuroc() {
        assertThat(Metrics.auroc(List.of(p(0.1), n(0.9)))).isZero();
    }

    @Test void empatesContamMeio() {
        assertThat(Metrics.auroc(List.of(p(0.5), n(0.5)))).isEqualTo(0.5);
        assertThat(Metrics.auprc(List.of(p(0.5), n(0.5)))).isEqualTo(0.5);
    }

    @Test void casoMistoConferidoAMao() {
        // ordem: P .9, N .8, P .7, N .6 -> pares P>N: (.9>.8, .9>.6, .7>.6) = 3 de 4
        List<Metrics.Scored> d = List.of(p(0.9), n(0.8), p(0.7), n(0.6));
        assertThat(Metrics.auroc(d)).isEqualTo(0.75);
        // AP = 1/2*1 + 1/2*(2/3)
        assertThat(Metrics.auprc(d)).isCloseTo(0.5 + 1.0 / 3, within(1e-12));
    }

    @Test void semPositivoOuNegativoDaNaN() {
        assertThat(Metrics.auroc(List.of(p(1)))).isNaN();
        assertThat(Metrics.auprc(List.of(n(1)))).isNaN();
    }

    @Test void recallAtKESpikeIn() {
        List<Integer> r = SpikeIn.ranks(List.of(0.9, 0.5, 0.2), java.util.Arrays.asList(0.95, 0.5, 0.1, null));
        assertThat(r).containsExactly(1, 3, 4, 4);
        assertThat(Metrics.recallAtK(r, 3)).isEqualTo(0.5);
    }
}
