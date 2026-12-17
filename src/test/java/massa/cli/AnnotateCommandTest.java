package massa.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import massa.core.GenomeBuild;
import massa.core.VariantNormalizer;
import massa.io.RsVariantInput;
import massa.source.dbsnp.FixtureFetcher;
import massa.source.dbsnp.RsResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class AnnotateCommandTest {
    @TempDir Path dir;

    @Test void entradaDeRsIdsResolveSobDemanda() throws Exception {
        Path rs = Files.writeString(dir.resolve("rs.txt"), "rs429358\nrs999999999\nrs79776210\n");
        RsVariantInput in = new RsVariantInput(rs, new RsResolver(new FixtureFetcher(), new VariantNormalizer(null)),
                GenomeBuild.GRCH38);
        List<String> keys = new ArrayList<>();
        in.iterator().forEachRemaining(r -> keys.add(r.key() + " " + r.inputId()));
        assertThat(keys).containsExactly("GRCh38:19:44908684:T:C rs429358", "GRCh38:1:230817770:G:A rs79776210");
        assertThat(in.unresolved()).isEqualTo(1); // rs999999999 nao tem fixture
    }

    @Test void ajudaDoAnnotate() {
        assertThat(new CommandLine(new Main()).execute("annotate", "--help")).isZero();
    }

    @Test void annotateComVcf() throws Exception {
        Path vcf = Path.of(getClass().getResource("/vcf/mini.vcf").toURI());
        Path fa = Path.of(getClass().getResource("/ref/mini.fa").toURI());
        int code = new CommandLine(new Main()).execute("annotate", "--vcf", vcf.toString(), "--fasta", fa.toString(),
                "--out", dir.resolve("out").toString(), "--format", "vcf,tsv,jsonl,parquet,html");
        assertThat(code).isZero();
        for (String f : List.of("massa.vcf.gz", "massa.vcf.gz.tbi", "massa.tsv", "massa.jsonl", "massa.parquet", "massa.html")) {
            assertThat(dir.resolve("out").resolve(f)).exists();
        }
        try (var store = massa.store.MassaStore.open(dir.resolve("out/massa.duckdb"));
             var rs = store.connection().createStatement().executeQuery("SELECT count(*) FROM variant")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(8);
        }
    }

    @Test void exigeUmaEntrada() {
        assertThat(new CommandLine(new Main()).execute("annotate", "--out", dir.toString())).isNotZero();
    }
}
