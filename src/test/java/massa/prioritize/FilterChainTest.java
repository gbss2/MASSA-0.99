package massa.prioritize;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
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

class FilterChainTest {
    @TempDir Path dir;
    final FilterChain chain = new FilterChain(FilterConfig.defaults());

    static AnnotationValue p(String v) { return AnnotationValue.present(v); }

    /** Variante rara, MODERATE, sem ClinVar; cada teste muda um campo. */
    static Map<String, AnnotationValue> base() {
        Map<String, AnnotationValue> m = new HashMap<>();
        m.put("gnomad.af", p("0.0001"));
        m.put("gnomad.af_grpmax", p("0.0002"));
        m.put("vep.impact", p("MODERATE"));
        m.put("vep.consequence", p("missense_variant"));
        return m;
    }

    FilterChain.Result eval(String filter, Double qual, Map<String, AnnotationValue> m) {
        return chain.evaluate(VariantView.of("GRCh38:1:100:A:G", filter, qual, m));
    }

    @Test void qualidadeReprova() {
        assertThat(eval("LowQual", 50.0, base())).isEqualTo(new FilterChain.Result(false, "quality"));
        assertThat(eval("PASS", 50.0, base())).isEqualTo(new FilterChain.Result(true, null));
    }

    @Test void frequenciaAltaReprova() {
        Map<String, AnnotationValue> m = base();
        m.put("gnomad.af_grpmax", p("0.05"));
        assertThat(eval(".", null, m)).isEqualTo(new FilterChain.Result(false, "frequency"));
    }

    @Test void ausenteNoGnomadPassaComoRara() {
        Map<String, AnnotationValue> m = base();
        m.put("gnomad.af", AnnotationValue.absent());
        m.put("gnomad.af_grpmax", AnnotationValue.absent());
        assertThat(eval("PASS", null, m)).isEqualTo(new FilterChain.Result(true, null));
    }

    @Test void frequenciaComErroPassaSemFiltrar() {
        Map<String, AnnotationValue> m = base();
        m.put("gnomad.af", AnnotationValue.error("fora do ar"));
        m.put("gnomad.af_grpmax", AnnotationValue.error("fora do ar"));
        assertThat(eval("PASS", null, m)).isEqualTo(new FilterChain.Result(true, "unfiltered:gnomad.af_grpmax"));
    }

    @Test void impactoBaixoReprova() {
        Map<String, AnnotationValue> m = base();
        m.put("vep.impact", p("LOW"));
        m.put("vep.consequence", p("synonymous_variant"));
        assertThat(eval("PASS", null, m)).isEqualTo(new FilterChain.Result(false, "consequence"));
    }

    @Test void alwaysKeepSalvaImpactoBaixo() {
        Map<String, AnnotationValue> m = base();
        m.put("vep.impact", p("LOW"));
        m.put("vep.consequence", p("splice_region_variant&synonymous_variant"));
        assertThat(eval("PASS", null, m).passed()).isTrue();
    }

    @Test void clinvarResgataFrequente() {
        Map<String, AnnotationValue> m = base();
        m.put("gnomad.af_grpmax", p("0.03"));
        m.put("clinvar.clnsig", p("Pathogenic"));
        m.put("clinvar.stars", p("2"));
        assertThat(eval("PASS", null, m)).isEqualTo(new FilterChain.Result(true, "rescued:frequency"));
        m.put("clinvar.stars", p("1"));
        assertThat(eval("PASS", null, m).passed()).isFalse();
    }

    @Test void vepNaoConsultadoPassaSemFiltrar() {
        Map<String, AnnotationValue> m = base();
        m.remove("vep.impact");
        m.remove("vep.consequence");
        assertThat(eval("PASS", null, m)).isEqualTo(new FilterChain.Result(true, "unfiltered:vep.impact"));
    }

    @Test void gravaFilterResultSemApagarVariantes() throws Exception {
        VariantKey a = VariantKey.parse("GRCh38:1:100:A:G");
        VariantKey b = VariantKey.parse("GRCh38:1:200:A:G");
        FakeSource src = new FakeSource(Map.of(
                a, Map.of("gnomad.af", "0.0001", "vep.impact", "HIGH", "vep.consequence", "stop_gained"),
                b, Map.of("gnomad.af", "0.2", "vep.impact", "HIGH", "vep.consequence", "stop_gained")),
                List.of("gnomad.af", "vep.impact", "vep.consequence"));
        VariantInput in = new VariantInput() {
            @Override public java.util.Iterator<VariantRow> iterator() {
                return List.of(new VariantRow(a, null, "PASS", 99.0, null), new VariantRow(b, null, "PASS", 99.0, null)).iterator();
            }
            @Override public String describe() { return "2"; }
        };
        try (MassaStore s = MassaStore.open(dir.resolve("f.duckdb"))) {
            String run = new AnnotationPipeline(s, List.of(src), PipelineConfig.defaults(GenomeBuild.GRCH38), null)
                    .run(in, new RunRecord("t", GenomeBuild.GRCH38, "x", "0", "{}"));
            assertThat(chain.run(s, run)).isEqualTo(1);
            assertThat(chain.run(s, run)).isEqualTo(1); // repetir substitui, nao duplica
            try (Statement st = s.connection().createStatement();
                 ResultSet rs = st.executeQuery("SELECT vkey, passed, failed_filter FROM filter_result ORDER BY vkey")) {
                rs.next();
                assertThat(rs.getString(1)).isEqualTo(a.toString());
                assertThat(rs.getBoolean(2)).isTrue();
                rs.next();
                assertThat(rs.getBoolean(2)).isFalse();
                assertThat(rs.getString(3)).isEqualTo("frequency");
                assertThat(rs.next()).isFalse();
            }
            try (Statement st = s.connection().createStatement(); ResultSet rs = st.executeQuery("SELECT count(*) FROM variant")) {
                rs.next();
                assertThat(rs.getInt(1)).isEqualTo(2);
            }
        }
    }
}
