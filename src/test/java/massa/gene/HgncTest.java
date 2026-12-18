package massa.gene;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.AnnotationValue.Status;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.pipeline.AnnotationPipeline;
import massa.pipeline.PipelineConfig;
import massa.pipeline.VariantInput;
import massa.source.FakeSource;
import massa.store.MassaStore;
import massa.store.RunRecord;
import massa.store.VariantRow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HgncTest {
    @TempDir Path dir;

    static HgncTable mini() throws Exception {
        return HgncTable.load(HgncTest.class.getResourceAsStream("/hgnc/mini.json"));
    }

    @Test
    void indices() throws Exception {
        HgncTable t = mini();
        assertThat(t.size()).isEqualTo(3);
        assertThat(t.bySymbol("brca1").gene().orElseThrow().hgncId()).isEqualTo("HGNC:1100");
        assertThat(t.bySymbol("PSCP").gene().orElseThrow().symbol()).isEqualTo("BRCA1");
        assertThat(t.bySymbol("FANCD1").gene().orElseThrow().symbol()).isEqualTo("BRCA2");
        HgncTable.Lookup amb = t.bySymbol("BRCC1");
        assertThat(amb.gene()).isEmpty();
        assertThat(amb.reasonOrNull()).contains("ambiguo").contains("BRCA1,MIR9999");
        assertThat(t.bySymbol("XYZ").reasonOrNull()).contains("desconhecido");
        assertThat(t.byEnsembl("ENSG00000139618.17").orElseThrow().symbol()).isEqualTo("BRCA2");
        assertThat(t.proteinCodingSymbols()).containsExactly("BRCA1", "BRCA2");
        assertThat(t.bySymbol("BRCA1").gene().orElseThrow().maneSelect()).contains("NM_007294.4");
    }

    @Test
    void derivadaRodaDepoisDoVep() throws Exception {
        VariantKey a = new VariantKey(GenomeBuild.GRCH38, "17", 43045712, "T", "C");
        VariantKey b = new VariantKey(GenomeBuild.GRCH38, "1", 100, "A", "G");
        VariantKey c = new VariantKey(GenomeBuild.GRCH38, "1", 200, "A", "G");
        FakeSource vep = new FakeSource(Map.of(a, Map.of("vep.gene_id", "ENSG00000012048"),
                c, Map.of("vep.gene_id", "ENSG00000000001")), List.of("vep.gene_id"));
        HgncSource hgnc = new HgncSource(mini(), null);
        VariantInput in = new VariantInput() {
            @Override public java.util.Iterator<VariantRow> iterator() {
                return List.of(a, b, c).stream().map(k -> new VariantRow(k, null, null, null, null)).iterator();
            }
            @Override public String describe() { return "3"; }
        };
        try (MassaStore s = MassaStore.open(dir.resolve("h.duckdb"))) {
            String run = new AnnotationPipeline(s, List.of(hgnc, vep), PipelineConfig.defaults(GenomeBuild.GRCH38), null)
                    .run(in, new RunRecord("t", GenomeBuild.GRCH38, "x", "0", "{}"));
            assertThat(get(s, run, a, "hgnc.symbol")).isEqualTo("PRESENT:BRCA1");
            assertThat(get(s, run, a, "hgnc.name")).isEqualTo("PRESENT:BRCA1 DNA repair associated");
            assertThat(get(s, run, a, "hgnc.omim_id")).isEqualTo("PRESENT:113705");
            assertThat(get(s, run, b, "hgnc.symbol")).isEqualTo("NOT_QUERIED:null");
            assertThat(get(s, run, c, "hgnc.symbol")).isEqualTo("ABSENT:null");
        }
        assertThat(hgnc.annotate(List.of(a)).get(a).values()).extracting(AnnotationValue::status)
                .containsOnly(Status.NOT_QUERIED);
    }

    private static String get(MassaStore s, String run, VariantKey k, String field) throws Exception {
        try (Statement st = s.connection().createStatement();
             ResultSet rs = st.executeQuery("SELECT status, value FROM annotation WHERE run_id = '" + run
                     + "' AND vkey = '" + k + "' AND field = '" + field + "'")) {
            return rs.next() ? rs.getString(1) + ":" + rs.getString(2) : "nada";
        }
    }
}
