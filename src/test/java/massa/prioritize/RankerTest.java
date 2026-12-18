package massa.prioritize;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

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
import massa.prioritize.acmg.FrequencyRules;
import massa.prioritize.acmg.PointsEngine;
import massa.source.FakeSource;
import massa.store.MassaStore;
import massa.store.RunRecord;
import massa.store.VariantRow;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RankerTest {
    @TempDir Path dir;
    static CompositeScore scorer;

    @BeforeAll static void load() throws Exception {
        scorer = CompositeScore.from(MassaYaml.resource("/massa/config/default.yaml"));
    }

    static VariantView view(String vkey, Map<String, String> present) {
        Map<String, AnnotationValue> m = new HashMap<>();
        present.forEach((k, v) -> m.put(k, AnnotationValue.present(v)));
        return VariantView.of(vkey, "PASS", null, m);
    }

    @Test void componenteAusenteRenormalizaOsPesos() {
        // so impacto (HIGH = 1) e acmg (0 pts = 0,4): pesos 0,25 e 0,25 viram 0,5 e 0,5
        CompositeScore.Score s = scorer.compute(view("GRCh38:1:1:A:G", Map.of("vep.impact", "HIGH")), 0, null);
        assertThat(s.score()).isCloseTo(0.7, within(1e-9));
        assertThat(s.missing()).containsExactly("rarity", "predictor", "phenotype");
        assertThat(s.components()).extracting(CompositeScore.Component::name).containsExactly("impact", "acmg");
    }

    @Test void tudoAusenteDaScoreNulo() {
        CompositeScore.Score s = scorer.compute(view("GRCh38:1:1:A:G", Map.of()), null, null);
        assertThat(s.score()).isNull();
        assertThat(s.missing()).hasSize(5);
    }

    @Test void desempatePorPontosEDepoisPorChave() {
        CompositeScore.Score same = new CompositeScore.Score(0.5, List.of(), List.of());
        List<Ranker.Ranked> r = Ranker.rank(List.of(
                new Ranker.Ranked("GRCh38:1:3:A:G", 0, same, 2),
                new Ranker.Ranked("GRCh38:1:2:A:G", 0, same, 4),
                new Ranker.Ranked("GRCh38:1:1:A:G", 0, same, 2),
                new Ranker.Ranked("GRCh38:1:9:A:G", 0, new CompositeScore.Score(null, List.of(), List.of()), 9)));
        assertThat(r).extracting(Ranker.Ranked::vkey)
                .containsExactly("GRCh38:1:2:A:G", "GRCh38:1:1:A:G", "GRCh38:1:3:A:G", "GRCh38:1:9:A:G");
        assertThat(r).extracting(Ranker.Ranked::rank).containsExactly(1, 2, 3, 4);
    }

    @Test void explicaComContribuicoesEAusentes() {
        CompositeScore.Score s = scorer.compute(view("GRCh38:1:1:A:G", Map.of("vep.impact", "HIGH")), 0, null);
        assertThat(Ranker.explain(new Ranker.Ranked("k", 3, s, 0)))
                .isEqualTo("rank 3; score 0.70 = impact 0.50 + acmg 0.20 (rarity, predictor, phenotype ausente)");
    }

    @Test void gravaRankingSoDasAprovadas() throws Exception {
        VariantKey a = VariantKey.parse("GRCh38:1:100:A:G");
        VariantKey b = VariantKey.parse("GRCh38:1:200:A:G");
        VariantKey c = VariantKey.parse("GRCh38:1:300:A:G");
        FakeSource src = new FakeSource(Map.of(
                a, Map.of("gnomad.af", "0.00001", "vep.impact", "HIGH", "vep.consequence", "stop_gained"),
                b, Map.of("gnomad.af", "0.002", "vep.impact", "MODERATE", "vep.consequence", "missense_variant"),
                c, Map.of("gnomad.af", "0.3", "vep.impact", "HIGH", "vep.consequence", "stop_gained")),
                List.of("gnomad.af", "vep.impact", "vep.consequence"));
        VariantInput in = new VariantInput() {
            @Override public java.util.Iterator<VariantRow> iterator() {
                return List.of(new VariantRow(a, null, "PASS", 99.0, null), new VariantRow(b, null, "PASS", 99.0, null),
                        new VariantRow(c, null, "PASS", 99.0, null)).iterator();
            }
            @Override public String describe() { return "3"; }
        };
        try (MassaStore s = MassaStore.open(dir.resolve("r.duckdb"))) {
            String run = new AnnotationPipeline(s, List.of(src), PipelineConfig.defaults(GenomeBuild.GRCH38), null)
                    .run(in, new RunRecord("t", GenomeBuild.GRCH38, "x", "0", "{}"));
            new FilterChain(FilterConfig.defaults()).run(s, run);
            Map<String, Object> cfg = MassaYaml.resource("/massa/config/default.yaml");
            new PointsEngine(List.of(new FrequencyRules(FrequencyRules.Thresholds.from(cfg), Map.of()))).run(s, run);
            List<Ranker.Ranked> r = new Ranker(scorer).run(s, run, Map.of());
            assertThat(r).extracting(Ranker.Ranked::vkey).containsExactly(a.toString(), b.toString());
            try (Statement st = s.connection().createStatement();
                 ResultSet rs = st.executeQuery("SELECT vkey, rank, missing_json FROM ranking ORDER BY rank")) {
                rs.next();
                assertThat(rs.getString(1)).isEqualTo(a.toString());
                assertThat(rs.getString(3)).contains("predictor").contains("phenotype");
                rs.next();
                assertThat(rs.getInt(2)).isEqualTo(2);
                assertThat(rs.next()).isFalse();
            }
        }
    }
}
