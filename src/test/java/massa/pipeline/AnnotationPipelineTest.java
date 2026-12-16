package massa.pipeline;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.source.FakeSource;
import massa.store.MassaStore;
import massa.store.RunRecord;
import massa.store.VariantRow;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AnnotationPipelineTest {
    @TempDir Path dir;

    /** n variantes sinteticas distintas, geradas sob demanda (sem lista em memoria). */
    static VariantInput synthetic(int n) {
        return new VariantInput() {
            @Override public Iterator<VariantRow> iterator() {
                return new Iterator<>() {
                    int i = 0;
                    @Override public boolean hasNext() { return i < n; }
                    @Override public VariantRow next() {
                        int p = ++i;
                        return new VariantRow(new VariantKey(GenomeBuild.GRCH38, "1", p, "A", "G"), "v" + p, null, null, null);
                    }
                };
            }
            @Override public String describe() { return "sintetico(" + n + ")"; }
        };
    }

    private static RunRecord rec() {
        return new RunRecord("teste", GenomeBuild.GRCH38, "sintetico", "0", "{}");
    }

    private static long q(MassaStore s, String sql) throws Exception {
        try (Statement st = s.connection().createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static FakeSource fake() {
        return new FakeSource(Map.of(), List.of("fake.x"));
    }

    @Test void tresLotes() throws Exception {
        List<Long> progress = new ArrayList<>();
        try (MassaStore s = MassaStore.open(dir.resolve("a.duckdb"))) {
            FakeSource f = fake();
            new AnnotationPipeline(s, List.of(f), PipelineConfig.defaults(GenomeBuild.GRCH38),
                    (done, err) -> progress.add(done)).run(synthetic(2500), rec());
            assertThat(progress).containsExactly(1000L, 2000L, 2500L);
            assertThat(f.calls()).isEqualTo(3);
            assertThat(q(s, "SELECT count(*) FROM variant")).isEqualTo(2500);
            assertThat(q(s, "SELECT count(*) FROM annotation WHERE status = 'ABSENT'")).isEqualTo(2500);
            assertThat(q(s, "SELECT count(*) FROM run WHERE status = 'DONE'")).isEqualTo(1);
        }
    }

    @Test void fonteQueFalhaViraErro() throws Exception {
        FakeSource bad = new FakeSource(Map.of(), List.of("bad.x")) {
            @Override public Map<VariantKey, Map<String, AnnotationValue>> annotate(List<VariantKey> b) {
                throw new IllegalStateException("fora do ar");
            }
        };
        try (MassaStore s = MassaStore.open(dir.resolve("b.duckdb"))) {
            new AnnotationPipeline(s, List.of(bad), PipelineConfig.defaults(GenomeBuild.GRCH38), null)
                    .run(synthetic(10), rec());
            assertThat(q(s, "SELECT count(*) FROM annotation WHERE status = 'ERROR'")).isEqualTo(10);
            assertThat(q(s, "SELECT count(*) FROM run WHERE status = 'DONE'")).isEqualTo(1);
        }
    }

    @Test void fonteLentaViraErro() throws Exception {
        FakeSource slow = new FakeSource(Map.of(), List.of("slow.x")) {
            @Override public Map<VariantKey, Map<String, AnnotationValue>> annotate(List<VariantKey> b) {
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return super.annotate(b);
            }
        };
        PipelineConfig cfg = new PipelineConfig(GenomeBuild.GRCH38, 1000, 4, Duration.ofSeconds(1));
        try (MassaStore s = MassaStore.open(dir.resolve("c.duckdb"))) {
            long t0 = System.nanoTime();
            new AnnotationPipeline(s, List.of(slow), cfg, null).run(synthetic(5), rec());
            assertThat(Duration.ofNanos(System.nanoTime() - t0)).isLessThan(Duration.ofSeconds(4));
            assertThat(q(s, "SELECT count(*) FROM annotation WHERE status = 'ERROR'")).isEqualTo(5);
        }
    }

    @Test void buildNaoSuportadoNaoEConsultado() throws Exception {
        FakeSource b37 = new FakeSource(Map.of(), List.of("f37.x"), EnumSet.of(GenomeBuild.GRCH37));
        try (MassaStore s = MassaStore.open(dir.resolve("d.duckdb"))) {
            new AnnotationPipeline(s, List.of(b37), PipelineConfig.defaults(GenomeBuild.GRCH38), null)
                    .run(synthetic(7), rec());
            assertThat(b37.calls()).isZero();
            assertThat(q(s, "SELECT count(*) FROM annotation WHERE status = 'NOT_QUERIED'")).isEqualTo(7);
        }
    }

    @Test void respeitaOMaxBatchSizeDaFonte() throws Exception {
        FakeSource small = new FakeSource(Map.of(), List.of("s.x")) {
            @Override public int maxBatchSize() { return 300; }
        };
        try (MassaStore s = MassaStore.open(dir.resolve("e.duckdb"))) {
            new AnnotationPipeline(s, List.of(small), PipelineConfig.defaults(GenomeBuild.GRCH38), null)
                    .run(synthetic(1000), rec());
            assertThat(small.calls()).isEqualTo(4);
        }
    }

    /** Memoria constante: roda no CI com -Xmx256m (ver ci.yml). */
    @Tag("slow")
    @Test void duzentasMilVariantes() throws Exception {
        try (MassaStore s = MassaStore.open(dir.resolve("f.duckdb"))) {
            new AnnotationPipeline(s, List.of(fake()), PipelineConfig.defaults(GenomeBuild.GRCH38), null)
                    .run(synthetic(200_000), rec());
            assertThat(q(s, "SELECT count(*) FROM variant")).isEqualTo(200_000);
        }
    }

}
