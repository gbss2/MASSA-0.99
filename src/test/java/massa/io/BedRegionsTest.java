package massa.io;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import massa.core.VariantKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BedRegionsTest {
    static BedRegions painel() throws Exception {
        return BedRegions.read(VcfInputTest.res("/bed/painel.bed"));
    }

    @Test
    void bordasDoIntervalo() throws Exception {
        BedRegions r = painel();
        assertThat(r.overlaps(VariantKey.parse("GRCh38:1:4:C:T"))).isFalse();
        assertThat(r.overlaps(VariantKey.parse("GRCh38:1:5:A:T"))).isTrue();
        assertThat(r.overlaps(VariantKey.parse("GRCh38:1:6:C:T"))).isTrue();
        assertThat(r.overlaps(VariantKey.parse("GRCh38:1:7:A:T"))).isFalse();
        assertThat(r.overlaps(VariantKey.parse("GRCh38:1:3:GCA:G"))).isTrue();
        assertThat(r.names(VariantKey.parse("GRCh38:1:5:A:T"))).containsExactly("R1");
        assertThat(r.totalBases()).isEqualTo(2);
        assertThat(r.regionNames()).containsExactly("R1");
    }

    @Test
    void erroComNumeroDaLinha(@TempDir Path dir) throws Exception {
        Path bad = Files.writeString(dir.resolve("x.bed"), "chr1\t10\t20\nchr1\t30\t30\n");
        assertThatThrownBy(() -> BedRegions.read(bad)).hasMessageContaining("linha 2");
        Path cols = Files.writeString(dir.resolve("y.bed"), "chr1 10 20\n");
        assertThatThrownBy(() -> BedRegions.read(cols)).hasMessageContaining("linha 1");
    }
}
