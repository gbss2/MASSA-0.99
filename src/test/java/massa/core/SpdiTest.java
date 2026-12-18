package massa.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class SpdiTest {
    @Test void parseEConversao() {
        Spdi s = Spdi.parse("NC_000001.11:230817769:G:A");
        assertThat(s.seqId()).isEqualTo("NC_000001.11");
        assertThat(s.position0()).isEqualTo(230817769);
        assertThat(s.deleted()).isEqualTo("G");
        assertThat(s.inserted()).isEqualTo("A");
        assertThat(s.toVariantKey(GenomeBuild.GRCH38).toString()).isEqualTo("GRCh38:1:230817770:G:A");
    }
    @Test void idaEVolta() {
        Spdi s = Spdi.parse("NC_000019.10:44908683:T:C");
        assertThat(Spdi.parse(s.toString())).isEqualTo(s);
    }
    @Test void semAncoraPedeReferencia() {
        assertThatThrownBy(() -> Spdi.parse("NC_000001.11:100::A").toVariantKey(GenomeBuild.GRCH38))
            .isInstanceOf(NeedsReferenceException.class);
        assertThatThrownBy(() -> Spdi.parse("NC_000001.11:100:AT:").toVariantKey(GenomeBuild.GRCH38))
            .isInstanceOf(NeedsReferenceException.class);
    }
    @Test void invalidos() {
        assertThatThrownBy(() -> Spdi.parse("NC_000001.11:1:A")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Spdi.parse("NC_000001.11:-1:A:G")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Spdi.parse(":1:A:G")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Spdi("NC_000001.11", 1, null, "G")).isInstanceOf(IllegalArgumentException.class);
    }
}
