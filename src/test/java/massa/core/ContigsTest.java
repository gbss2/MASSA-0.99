package massa.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ContigsTest {
    @Test void removePrefixoChr() { assertThat(Contigs.normalize("chr1")).isEqualTo("1"); }
    @Test void caixaMista() { assertThat(Contigs.normalize("CHRx")).isEqualTo("X"); }
    @Test void chrMviraMT() { assertThat(Contigs.normalize("chrM")).isEqualTo("MT"); }
    @Test void mtPermanece() { assertThat(Contigs.normalize("MT")).isEqualTo("MT"); }
    @Test void contigNaoPrimario() { assertThat(Contigs.isPrimary("GL000219.1")).isFalse(); }
    @Test void refSeqGrch38() { assertThat(Contigs.fromRefSeq("NC_000001.11", GenomeBuild.GRCH38)).isEqualTo("1"); }
    @Test void refSeqDeOutroBuild() {
        assertThatThrownBy(() -> Contigs.fromRefSeq("NC_000001.10", GenomeBuild.GRCH38))
            .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void toRefSeqGrch37() { assertThat(Contigs.toRefSeq("2", GenomeBuild.GRCH37)).isEqualTo("NC_000002.11"); }

    @Test void parseBuild() {
        assertThat(GenomeBuild.parse("GRCh38.p14")).isEqualTo(GenomeBuild.GRCH38);
        assertThat(GenomeBuild.parse("b37")).isEqualTo(GenomeBuild.GRCH37);
        assertThatThrownBy(() -> GenomeBuild.parse("hg18")).isInstanceOf(IllegalArgumentException.class);
    }
}
