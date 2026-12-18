package massa.source.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import massa.cli.Main;
import massa.core.AnnotationValue;
import massa.core.AnnotationValue.Status;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.data.DataManager;
import massa.data.TabixIndexer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class CaddSourceTest {
    @TempDir Path tmp;

    @Test
    void phredERaw() throws Exception {
        Path gz = AlphaMissenseSourceTest.write(tmp, CaddSource.FILE, """
                ## CADD GRCh38-v1.7 (c) University of Washington
                #Chrom\tPos\tRef\tAlt\tRawScore\tPHRED
                1\t10001\tT\tA\t0.702541\t8.478
                1\t10001\tT\tC\t0.750954\t8.921
                """);
        TabixIndexer.ensureIndexed(gz, new TabixIndexer.Spec(1, 2, '#', 0));
        try (CaddSource s = new CaddSource(gz, GenomeBuild.GRCH38)) {
            VariantKey c = VariantKey.parse("GRCh38:1:10001:T:C");
            VariantKey g = VariantKey.parse("GRCh38:1:10001:T:G");
            Map<VariantKey, Map<String, AnnotationValue>> r = s.annotate(List.of(c, g));
            assertThat(r.get(c).get("cadd.phred").value()).isEqualTo("8.921");
            assertThat(r.get(c).get("cadd.raw").value()).isEqualTo("0.750954");
            assertThat(r.get(g).get("cadd.phred").status()).isEqualTo(Status.ABSENT);
        }
    }

    @Test
    void downloadExigeAceiteDaLicenca() throws Exception {
        Path dir = tmp.resolve("data");
        assertThatThrownBy(() -> new DataManager(dir).download("cadd", GenomeBuild.GRCH38))
                .hasMessageContaining("--accept-license cadd-noncommercial");
        assertThat(new CommandLine(new Main()).execute("data", "download", "cadd", "--dir", dir.toString())).isEqualTo(3);
        // aceita a licenca: ainda e manual, entao imprime a receita e sai 3 sem baixar nada
        assertThatThrownBy(() -> new DataManager(dir).download("cadd", GenomeBuild.GRCH38, java.util.Set.of("cadd-noncommercial")))
                .hasMessageContaining("81 GB");
        assertThat(Files.exists(dir.resolve("cadd"))).isFalse();
    }
}
