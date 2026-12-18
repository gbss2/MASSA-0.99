package massa.prioritize.inherit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.core.VariantNormalizer;
import massa.io.VcfInput;
import massa.pipeline.AnnotationPipeline;
import massa.pipeline.PipelineConfig;
import massa.prioritize.VariantView;
import massa.prioritize.acmg.Evidence;
import massa.source.FakeSource;
import massa.store.MassaStore;
import massa.store.RunRecord;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** trio.vcf: de novo, de novo com pai de baixa profundidade, recessivo, par composto em GENE4, ligado ao X. */
class InheritanceAnnotatorTest {
    @TempDir static Path dir;
    static Map<String, List<InheritanceAnnotator.Call>> calls;
    static Pedigree.Trio trio;
    static final String DENOVO = "GRCh38:1:1000:A:G";
    static final String LOWDP = "GRCh38:1:2000:C:T";
    static final String HOMREC = "GRCh38:1:3000:G:A";
    static final String PAT = "GRCh38:2:4000:T:C";
    static final String MAT = "GRCh38:2:5000:A:T";
    static final String XLINK = "GRCh38:X:6000:C:G";

    static Path res(String p) throws Exception {
        return Path.of(InheritanceAnnotatorTest.class.getResource(p).toURI());
    }

    @BeforeAll static void runTrio() throws Exception {
        trio = Pedigree.read(res("/ped/trio.ped")).trio().orElseThrow();
        Map<VariantKey, Map<String, String>> genes = new HashMap<>();
        for (String k : List.of(DENOVO, LOWDP, HOMREC, PAT, MAT, XLINK)) {
            genes.put(VariantKey.parse(k), Map.of("vep.gene", k.equals(PAT) || k.equals(MAT) ? "GENE4" : "G" + k.split(":")[2]));
        }
        FakeSource src = new FakeSource(genes, List.of("vep.gene"));
        try (MassaStore s = MassaStore.open(dir.resolve("t.duckdb"));
             VcfInput in = new VcfInput(res("/vcf/trio.vcf"), null, new VariantNormalizer(null), "kid", trio.samples())) {
            String run = new AnnotationPipeline(s, List.of(src), PipelineConfig.defaults(GenomeBuild.GRCH38), null)
                    .run(in, new RunRecord("t", GenomeBuild.GRCH38, "x", "0", "{}"));
            try (Statement st = s.connection().createStatement();
                 ResultSet rs = st.executeQuery("SELECT count(*), count(DISTINCT sample) FROM genotype")) {
                rs.next();
                assertThat(rs.getInt(1)).isEqualTo(18);
                assertThat(rs.getInt(2)).isEqualTo(3);
            }
            Set<String> all = new HashSet<>(List.of(DENOVO, LOWDP, HOMREC, PAT, MAT, XLINK));
            calls = new InheritanceAnnotator(trio).run(s, run, all);
        }
    }

    static List<InheritanceAnnotator.Mode> modes(String k) {
        return calls.getOrDefault(k, List.of()).stream().map(InheritanceAnnotator.Call::mode).toList();
    }

    @Test void leTrioDoPed() {
        assertThat(trio.child().id()).isEqualTo("kid");
        assertThat(trio.child().sex()).isEqualTo(Pedigree.Sex.MALE);
        assertThat(trio.samples()).containsExactly("kid", "dad", "mom");
    }

    @Test void deNovoSoComPaisBemCobertos() {
        assertThat(modes(DENOVO)).containsExactly(InheritanceAnnotator.Mode.DE_NOVO);
        assertThat(modes(LOWDP)).isEmpty();
    }

    @Test void recessivoHomozigoto() {
        assertThat(modes(HOMREC)).containsExactly(InheritanceAnnotator.Mode.HOM_RECESSIVE);
    }

    @Test void heterozigotoCompostoApontaAOutraVariante() {
        assertThat(calls.get(PAT)).singleElement().isEqualTo(new InheritanceAnnotator.Call(InheritanceAnnotator.Mode.COMP_HET, "candidate:" + MAT));
        assertThat(calls.get(MAT)).singleElement().extracting(InheritanceAnnotator.Call::detail).isEqualTo("candidate:" + PAT);
    }

    @Test void ligadoAoXEmMenino() {
        assertThat(modes(XLINK)).containsExactly(InheritanceAnnotator.Mode.X_LINKED);
    }

    @Test void evidenciasSoSugeridas() {
        InheritanceRules r = new InheritanceRules(calls);
        List<Evidence> dn = r.evaluate(VariantView.of(DENOVO, "PASS", null, Map.<String, AnnotationValue>of()), List.of());
        assertThat(dn).singleElement().satisfies(e -> {
            assertThat(e.code()).isEqualTo("PS2");
            assertThat(e.state()).isEqualTo(Evidence.State.SUGGESTED);
        });
        assertThat(r.evaluate(VariantView.of(PAT, "PASS", null, Map.<String, AnnotationValue>of()), List.of()))
                .singleElement().satisfies(e -> assertThat(e.code()).isEqualTo("PM3"));
    }

    @Test void amostraDoPedForaDoVcfEErro() throws Exception {
        Path vcf = res("/vcf/trio.vcf");
        assertThatThrownBy(() -> new VcfInput(vcf, null, new VariantNormalizer(null), null, List.of("kid", "tio")))
                .hasMessageContaining("tio");
    }
}
