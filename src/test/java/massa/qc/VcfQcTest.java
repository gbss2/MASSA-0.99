package massa.qc;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import massa.config.MassaConfig;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.prioritize.inherit.Pedigree;
import massa.store.MassaStore;
import massa.store.RunRecord;
import massa.store.SampleCall;
import massa.store.VariantRow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VcfQcTest {
    @TempDir Path dir;

    static VariantRow row(String chrom, int pos, String ref, String alt, String filter, String gt, String id, List<SampleCall> calls) {
        return new VariantRow(VariantKey.parse("GRCh38:" + chrom + ":" + pos + ":" + ref + ":" + alt), id, filter, 50.0, gt, calls);
    }

    @Test void titvDeConjuntoConhecido() throws Exception {
        try (MassaStore s = MassaStore.open(dir.resolve("a.duckdb"))) {
            String run = s.beginRun(new RunRecord("t", GenomeBuild.GRCH38, "x.vcf", "abc", "{}"));
            s.insertVariants(run, List.of(
                    row("1", 100, "A", "G", "PASS", "0/1", "rs1", List.of()), row("1", 200, "G", "A", "PASS", "0/1", null, List.of()),
                    row("1", 300, "C", "T", "PASS", "1/1", null, List.of()), row("1", 400, "T", "C", "PASS", "0/1", null, List.of()),
                    row("2", 100, "A", "C", "LowQual", "0/1", null, List.of()), row("2", 200, "G", "T", ".", "1/1", null, List.of()),
                    row("2", 300, "A", "AT", "PASS", "0/1", null, List.of())));
            VcfQc.Metrics m = VcfQc.compute(s, run, null);
            assertThat(m.snvs()).isEqualTo(6);
            assertThat(m.indels()).isEqualTo(1);
            assertThat(m.transitions()).isEqualTo(4);
            assertThat(m.transversions()).isEqualTo(2);
            assertThat(m.titv()).isEqualTo(2.0);
            assertThat(m.het()).isEqualTo(5);
            assertThat(m.homAlt()).isEqualTo(2);
            assertThat(m.filteredFraction()).isEqualTo(1.0 / 7);
            assertThat(m.rsFraction()).isEqualTo(1.0 / 7);
            assertThat(m.perChromosome()).containsEntry("1", 4L).containsEntry("2", 3L);
        }
    }

    @Test void cadaAlertaEDisparadoPorUmConjuntoSintetico() throws Exception {
        Map<String, Object> cfg = MassaConfig.load(null);
        // titv baixo, het/hom alto, muitos filtrados, poucas variantes (wes)
        try (MassaStore s = MassaStore.open(dir.resolve("b.duckdb"))) {
            String run = s.beginRun(new RunRecord("t", GenomeBuild.GRCH38, "x.vcf", "abc", "{}"));
            List<VariantRow> rows = new ArrayList<>();
            rows.add(row("1", 1, "A", "G", "PASS", "0/1", null, List.of()));
            for (int i = 0; i < 4; i++) rows.add(row("1", 10 + i, "A", "C", "LowQual", "0/1", null, List.of()));
            s.insertVariants(run, rows);
            var flags = QcFlags.evaluate(VcfQc.compute(s, run, null), QcFlags.DataType.WES, cfg);
            assertThat(flags).extracting(QcFlags.Flag::code).containsExactlyInAnyOrder("titv_low", "many_filtered", "few_variants");
            // painel: Ti/Tv nao se aplica
            assertThat(QcFlags.evaluate(VcfQc.compute(s, run, null), QcFlags.DataType.PANEL, cfg))
                    .extracting(QcFlags.Flag::code).doesNotContain("titv_low", "few_variants");
        }
        // het/hom fora do intervalo e sexo incompativel: pai declarado masculino com heterozigotos em X fora das PAR
        try (MassaStore s = MassaStore.open(dir.resolve("c.duckdb"))) {
            String run = s.beginRun(new RunRecord("t", GenomeBuild.GRCH38, "x.vcf", "abc", "{}"));
            s.insertVariants(run, List.of(
                    row("X", 5_000_000, "A", "G", "PASS", "0/1", null, List.of(new SampleCall("dad", "0/1", 30, 99))),
                    row("X", 6_000_000, "C", "T", "PASS", "1/1", null, List.of(new SampleCall("dad", "1/1", 30, 99))),
                    row("X", 20_000, "G", "A", "PASS", "1/1", null, List.of(new SampleCall("dad", "0/1", 30, 99)))));
            Path ped = Path.of(getClass().getResource("/ped/trio.ped").toURI());
            VcfQc.Metrics m = VcfQc.compute(s, run, Pedigree.read(ped));
            assertThat(m.maleX()).filteredOn(x -> x.sample().equals("dad")).singleElement()
                    .satisfies(x -> assertThat(x.hetFraction()).isEqualTo(0.5)); // a da PAR1 (pos 20000) fica fora
            var flags = QcFlags.evaluate(m, QcFlags.DataType.PANEL, cfg);
            assertThat(flags).extracting(QcFlags.Flag::code).contains("sex_mismatch", "hethom_out");
            assertThat(flags).allSatisfy(f -> assertThat(f.message()).doesNotContain("dad"));
        }
    }

    @Test void comandoQcImprimeMetricasEAvisaSemBloquear() throws Exception {
        Path db = dir.resolve("d.duckdb");
        String run;
        try (MassaStore s = MassaStore.open(db)) {
            run = s.beginRun(new RunRecord("t", GenomeBuild.GRCH38, "x.vcf", "abc", "{}"));
            s.insertVariants(run, List.of(row("1", 100, "A", "G", "PASS", "0/1", null, List.of())));
        }
        assertThat(massa.cli.Main.commandLine().execute("qc", "--db", db.toString(), "--run", run, "--data-type", "wes")).isZero();
        assertThat(massa.cli.Main.commandLine().execute("qc", "--db", db.toString(), "--run", run, "--data-type", "rna")).isEqualTo(2);
        assertThat(massa.cli.Main.commandLine().execute("qc", "--db", db.toString(), "--run", run, "--comment")).isEqualTo(2);
        assertThat(Files.exists(db)).isTrue();
    }
}
