package massa.source.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.AnnotationValue.Status;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.data.TabixIndexer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RevelSourceTest {
    @TempDir Path tmp;

    @Test
    void maiorEscoreEAusente() throws Exception {
        Path gz = AlphaMissenseSourceTest.write(tmp, "revel_grch38.tsv.gz", """
                chrom\tpos\tref\talt\trevel
                1\t35142\tG\tA\t0.027
                1\t35142\tG\tA\t0.035
                1\t35143\tT\tC\t0.912
                """);
        assertThatThrownBy(() -> new RevelSource(gz, GenomeBuild.GRCH38)).hasMessageContaining("tabix -s1 -b2 -e2");
        TabixIndexer.ensureIndexed(gz, new TabixIndexer.Spec(1, 2, '#', 1));
        try (RevelSource s = new RevelSource(gz, GenomeBuild.GRCH38)) {
            VariantKey a = VariantKey.parse("GRCh38:1:35142:G:A");
            VariantKey b = VariantKey.parse("GRCh38:1:35143:T:C");
            VariantKey none = VariantKey.parse("GRCh38:2:100:A:C");
            Map<VariantKey, Map<String, AnnotationValue>> r = s.annotate(List.of(a, b, none));
            assertThat(r.get(a).get("revel.score").value()).isEqualTo("0.035");
            assertThat(r.get(b).get("revel.score").value()).isEqualTo("0.912");
            assertThat(r.get(none).get("revel.score").status()).isEqualTo(Status.ABSENT);
            assertThat(s.info().version()).startsWith("revel_grch38.tsv.gz ");
        }
    }
}
