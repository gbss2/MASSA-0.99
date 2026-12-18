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
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import massa.source.AccessMode;
import massa.source.FakeSource;
import massa.source.SourceRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
        assertThat(Main.commandLine().execute("annotate", "--help")).isZero();
    }

    @Test void annotateComVcf() throws Exception {
        Path vcf = Path.of(getClass().getResource("/vcf/mini.vcf").toURI());
        Path fa = Path.of(getClass().getResource("/ref/mini.fa").toURI());
        int code = Main.commandLine().execute("annotate", "--vcf", vcf.toString(), "--fasta", fa.toString(),
                "--out", dir.resolve("out").toString(), "--format", "vcf,tsv,jsonl,parquet,html",
                "--data-dir", dir.resolve("vazio").toString());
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
        assertThat(Main.commandLine().execute("annotate", "--out", dir.toString())).isEqualTo(Main.USAGE);
    }

    @Test void duasEntradasSaoErroDeUso() throws Exception {
        Path vcf = Path.of(getClass().getResource("/vcf/mini.vcf").toURI());
        assertThat(Main.commandLine().execute("annotate", "--vcf", vcf.toString(), "--rs", vcf.toString(),
                "--out", dir.toString())).isEqualTo(Main.USAGE);
    }

    @Test void fonteExplicitaNaoInstaladaSai3() throws Exception {
        Path vcf = Path.of(getClass().getResource("/vcf/mini.vcf").toURI());
        Path fa = Path.of(getClass().getResource("/ref/mini.fa").toURI());
        assertThat(Main.commandLine().execute("annotate", "--vcf", vcf.toString(), "--fasta", fa.toString(),
                "--sources", "clinvar", "--data-dir", dir.resolve("vazio").toString(), "--out", dir.resolve("o").toString()))
                .isEqualTo(Main.NOT_INSTALLED);
    }

    @Test void chaveDeConfigDesconhecidaSai2() throws Exception {
        Path vcf = Path.of(getClass().getResource("/vcf/mini.vcf").toURI());
        Path yaml = Files.writeString(dir.resolve("c.yaml"), "filtros: {}\n");
        assertThat(Main.commandLine().execute("annotate", "--vcf", vcf.toString(), "--config", yaml.toString(),
                "--out", dir.resolve("o").toString())).isEqualTo(Main.USAGE);
    }

    @Test void fluxoCompletoComFonteFalsaResumoJsonERuns() throws Exception {
        Path vcf = Path.of(getClass().getResource("/vcf/mini.vcf").toURI());
        Path fa = Path.of(getClass().getResource("/ref/mini.fa").toURI());
        SourceRegistry original = AnnotateCommand.registry;
        PrintStream oldOut = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try {
            AnnotateCommand.registry = new SourceRegistry().register("fake", AccessMode.FILE,
                    c -> new FakeSource(Map.of(), List.of("fake.x")));
            System.setOut(new PrintStream(buf, true, StandardCharsets.UTF_8));
            int code = Main.commandLine().execute("annotate", "--vcf", vcf.toString(), "--fasta", fa.toString(),
                    "--sources", "fake", "--data-dir", dir.resolve("vazio").toString(), "--out", dir.resolve("o").toString());
            assertThat(code).isZero();
            JsonNode j = new ObjectMapper().readTree(buf.toString(StandardCharsets.UTF_8).trim());
            assertThat(j.get("variants").asLong()).isEqualTo(8);
            assertThat(j.get("errors_by_source").size()).isZero();
            assertThat(j.get("outputs")).hasSize(2);
            assertThat(dir.resolve("o/massa.tsv")).exists();
            assertThat(dir.resolve("o/massa.html")).exists();
            String runId = j.get("run_id").asText();
            buf.reset();
            assertThat(Main.commandLine().execute("runs", "--db", dir.resolve("o/massa.duckdb").toString())).isZero();
            assertThat(buf.toString(StandardCharsets.UTF_8)).contains(runId);
            assertThat(Main.commandLine().execute("export", "--db", dir.resolve("o/massa.duckdb").toString(),
                    "--run", runId, "--format", "jsonl", "--out", dir.resolve("e").toString())).isZero();
            assertThat(dir.resolve("e/massa.jsonl")).exists();
            assertThat(Main.commandLine().execute("export", "--db", dir.resolve("o/massa.duckdb").toString(),
                    "--run", "nao-existe", "--out", dir.resolve("e").toString())).isEqualTo(Main.USAGE);
            try (var store = massa.store.MassaStore.open(dir.resolve("o/massa.duckdb"));
                 var rs = store.connection().createStatement().executeQuery("SELECT count(*) FROM ranking")) {
                rs.next();
                assertThat(rs.getInt(1)).isPositive();
            }
        } finally {
            System.setOut(oldOut);
            AnnotateCommand.registry = original;
        }
    }

    @Test void ajudaListaTodosOsSubcomandos() {
        assertThat(Main.commandLine().getSubcommands().keySet()).contains("data", "annotate", "export", "runs", "serve", "bench",
                "validate", "enrich", "serve-agents");
        assertThat(Main.commandLine().execute("--help")).isZero();
    }
}
