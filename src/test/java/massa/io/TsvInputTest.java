package massa.io;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import massa.core.GenomeBuild;
import massa.core.VariantNormalizer;
import massa.store.VariantRow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TsvInputTest {
    @Test
    void duasValidasDoisErros() throws Exception {
        try (TsvInput in = new TsvInput(VcfInputTest.res("/tsv/mini.tsv"), GenomeBuild.GRCH38, new VariantNormalizer(null))) {
            List<VariantRow> rows = new ArrayList<>();
            in.iterator().forEachRemaining(rows::add);
            assertThat(rows).extracting(r -> r.key().toString()).containsExactly("GRCh38:1:2:G:A", "GRCh38:1:14:G:C");
            assertThat(rows).extracting(VariantRow::inputId).containsExactly("v1", null);
            assertThat(in.stats().lineErrors).isEqualTo(2);
            assertThat(in.stats().messages()).hasSize(2).first().asString().startsWith("linha 3");
        }
    }

    @Test
    void csvECabecalhoInvalido(@TempDir Path dir) throws Exception {
        Path csv = Files.writeString(dir.resolve("a.csv"), "alt,ref,pos,chrom\nA,G,2,1\n");
        try (TsvInput in = new TsvInput(csv, GenomeBuild.GRCH38, new VariantNormalizer(null))) {
            assertThat(in.iterator().next().key().toString()).isEqualTo("GRCh38:1:2:G:A");
        }
        Path bad = Files.writeString(dir.resolve("b.tsv"), "1\t2\tG\tA\n");
        assertThatThrownBy(() -> new TsvInput(bad, GenomeBuild.GRCH38, new VariantNormalizer(null)))
                .hasMessageContaining("chrom, pos, ref, alt");
        assertThatThrownBy(() -> new TsvInput(csv, null, new VariantNormalizer(null))).hasMessageContaining("--assembly");
    }
}
