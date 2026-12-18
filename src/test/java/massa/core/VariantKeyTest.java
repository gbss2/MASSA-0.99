package massa.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class VariantKeyTest {
    private static final GenomeBuild B = GenomeBuild.GRCH38;

    @Test void idaEVolta() {
        VariantKey k = new VariantKey(B, "chr1", 230817770, "G", "A");
        assertThat(k.toString()).isEqualTo("GRCh38:1:230817770:G:A");
        assertThat(VariantKey.parse(k.toString())).isEqualTo(k);
    }
    @Test void posicaoZeroRejeitada() {
        assertThatThrownBy(() -> new VariantKey(B, "1", 0, "A", "G")).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void minusculasConvertidas() {
        assertThat(new VariantKey(B, "1", 5, "ac", "g").ref()).isEqualTo("AC");
    }
    @Test void alelo_N_aceito() {
        assertThat(new VariantKey(B, "1", 5, "N", "A").ref()).isEqualTo("N");
    }
    @Test void alelosEspeciaisRejeitados() {
        for (String alt : new String[] {"-", "*", "<DEL>", ""}) {
            assertThatThrownBy(() -> new VariantKey(B, "1", 5, "A", alt)).isInstanceOf(IllegalArgumentException.class);
        }
    }
    @Test void refIgualAltRejeitado() {
        assertThatThrownBy(() -> new VariantKey(B, "1", 5, "A", "a")).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void nulosRejeitados() {
        assertThatThrownBy(() -> new VariantKey(null, "1", 5, "A", "G")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VariantKey(B, "1", 5, null, "G")).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void parseInvalido() {
        assertThatThrownBy(() -> VariantKey.parse("GRCh38:1:5:A")).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void ordemDeContigs() {
        List<VariantKey> l = new ArrayList<>(List.of(
            VariantKey.parse("GRCh38:GL000219.1:1:A:G"), VariantKey.parse("GRCh38:MT:1:A:G"),
            VariantKey.parse("GRCh38:Y:1:A:G"), VariantKey.parse("GRCh38:X:1:A:G"),
            VariantKey.parse("GRCh38:10:1:A:G"), VariantKey.parse("GRCh38:2:7:A:G"),
            VariantKey.parse("GRCh38:2:7:A:C"), VariantKey.parse("GRCh38:2:5:A:G"),
            VariantKey.parse("GRCh37:22:1:A:G"), VariantKey.parse("GRCh38:23:1:A:G")));
        Collections.shuffle(l, new java.util.Random(1));
        Collections.sort(l);
        assertThat(l).extracting(VariantKey::toString).containsExactly(
            "GRCh37:22:1:A:G", "GRCh38:2:5:A:G", "GRCh38:2:7:A:C", "GRCh38:2:7:A:G", "GRCh38:10:1:A:G",
            "GRCh38:X:1:A:G", "GRCh38:Y:1:A:G", "GRCh38:MT:1:A:G", "GRCh38:23:1:A:G", "GRCh38:GL000219.1:1:A:G");
    }
}
