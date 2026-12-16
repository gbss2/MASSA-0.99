package massa.bench;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import massa.store.VariantRow;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SyntheticVariantsTest {
    @TempDir static Path dir;
    static Path vcf;

    @BeforeAll
    static void write() {
        vcf = dir.resolve("clinvar.vcf.gz");
        FakeClinvar.write(vcf, 500, 7);
    }

    @Test
    void mesmaSementeMesmaAmostra() {
        var a = SyntheticVariants.fromClinvar(vcf, 100, 42);
        var b = SyntheticVariants.fromClinvar(vcf, 100, 42);
        var c = SyntheticVariants.fromClinvar(vcf, 100, 43);
        assertThat(a.rows()).hasSize(100).isEqualTo(b.rows());
        assertThat(c.rows()).isNotEqualTo(a.rows());
        assertThat(a.filled()).isZero();
    }

    @Test
    void completaComSnvsQuandoNPassaDoArquivo() {
        var s = SyntheticVariants.fromClinvar(vcf, 800, 42);
        List<VariantRow> rows = s.rows();
        assertThat(rows).hasSize(800);
        assertThat(rows.stream().map(VariantRow::key).distinct().count()).isEqualTo(800);
        assertThat(s.filled()).isGreaterThanOrEqualTo(800 - (int) s.recordsRead());
        assertThat(rows).allSatisfy(r -> {
            assertThat(r.key().ref()).hasSize(1);
            assertThat(r.key().alt()).hasSize(1).isNotEqualTo(r.key().ref());
        });
    }
}
