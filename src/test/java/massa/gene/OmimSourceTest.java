package massa.gene;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.AnnotationValue.Status;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.io.out.HtmlReport;
import massa.io.out.TsvOutput;
import massa.pipeline.AnnotationPipeline;
import massa.pipeline.PipelineConfig;
import massa.pipeline.VariantInput;
import massa.source.FakeSource;
import massa.store.MassaStore;
import massa.store.RunRecord;
import massa.store.VariantRow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Dados sinteticos (GENEA, GENEB, GENEC): nenhum dado real do OMIM fica no repositorio. */
class OmimSourceTest {
    @TempDir Path dir;

    static OmimSource mini() throws Exception {
        return new OmimSource(Path.of(OmimSourceTest.class.getResource("/omim/genemap2-mini.txt").toURI()));
    }

    @Test
    void fenotiposChave3EHeranca() throws Exception {
        OmimSource s = mini();
        assertThat(s.info().version()).isEqualTo("2026-11-30");
        VariantKey a = VariantKey.parse("GRCh38:1:1500:A:G");
        VariantKey b = VariantKey.parse("GRCh38:2:1500:A:G");
        VariantKey c = VariantKey.parse("GRCh38:3:1500:A:G");
        VariantKey x = VariantKey.parse("GRCh38:4:1500:A:G");
        VariantKey nq = VariantKey.parse("GRCh38:5:1500:A:G");
        Map<VariantKey, Map<String, AnnotationValue>> r = s.derive(List.of(a, b, c, x, nq), Map.of(
                a, Map.of("vep.gene", AnnotationValue.present("GENEA")),
                b, Map.of("vep.gene", AnnotationValue.present("geneb")),
                c, Map.of("vep.gene", AnnotationValue.present("GENEC")),
                x, Map.of("vep.gene", AnnotationValue.present("OUTRO"))));
        assertThat(r.get(a).get("omim.gene_mim").value()).isEqualTo("900001");
        assertThat(r.get(a).get("omim.phenotypes").value())
                .isEqualTo("Doenca sintetica um [900101]|Doenca sintetica dois [900103]");
        assertThat(r.get(a).get("omim.inheritance").value()).isEqualTo("AD,AR,XL");
        assertThat(r.get(b).get("omim.phenotypes").value()).isEqualTo("Doenca sintetica tres");
        assertThat(r.get(b).get("omim.inheritance").value()).isEqualTo("MT");
        assertThat(r.get(c).get("omim.gene_mim").value()).isEqualTo("900003");
        assertThat(r.get(c).get("omim.phenotypes").status()).isEqualTo(Status.ABSENT);
        assertThat(r.get(x).values()).extracting(AnnotationValue::status).containsOnly(Status.ABSENT);
        assertThat(r.get(nq).values()).extracting(AnnotationValue::status).containsOnly(Status.NOT_QUERIED);
    }

    @Test
    void notaDeLicencaNoRodape() throws Exception {
        VariantKey a = VariantKey.parse("GRCh38:1:1500:A:G");
        FakeSource vep = new FakeSource(Map.of(a, Map.of("vep.gene", "GENEA")), List.of("vep.gene"));
        VariantInput in = new VariantInput() {
            @Override public java.util.Iterator<VariantRow> iterator() { return List.of(new VariantRow(a, null, null, null, null)).iterator(); }
            @Override public String describe() { return "1"; }
        };
        try (MassaStore s = MassaStore.open(dir.resolve("o.duckdb"))) {
            String run = new AnnotationPipeline(s, List.of(vep, mini()), PipelineConfig.defaults(GenomeBuild.GRCH38), null)
                    .run(in, new RunRecord("t", GenomeBuild.GRCH38, "x", "0", "{}"));
            TsvOutput.write(s, run, dir.resolve("o.tsv"));
            HtmlReport.write(s, run, dir.resolve("o.html"), 10);
        }
        List<String> tsv = Files.readAllLines(dir.resolve("o.tsv"));
        assertThat(tsv.get(tsv.size() - 1)).startsWith("# nota: Contem dados do OMIM");
        assertThat(Files.readString(dir.resolve("o.html"))).contains("<p class=\"nota\">Contem dados do OMIM");
    }
}
