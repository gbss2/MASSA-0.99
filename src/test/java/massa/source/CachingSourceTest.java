package massa.source;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.VariantKey;
import massa.store.AnnotationCache;
import massa.store.MassaStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CachingSourceTest {
    @TempDir Path dir;
    private MassaStore store;
    private AnnotationCache cache;
    private final VariantKey a = VariantKey.parse("GRCh38:1:100:A:G");
    private final VariantKey b = VariantKey.parse("GRCh38:1:200:C:T");
    private final List<String> fields = List.of("f.sig");

    @BeforeEach void open() throws Exception {
        store = MassaStore.open(dir.resolve("c.duckdb"));
        cache = new AnnotationCache(store);
    }

    @AfterEach void close() throws Exception { store.close(); }

    private FakeSource fake(String version) {
        return new FakeSource(Map.of(a, Map.of("f.sig", "Pathogenic")), fields) {
            @Override public SourceInfo info() {
                return new SourceInfo("fake", version, LocalDate.of(2026, 1, 1), AccessMode.API, "t", null);
            }
        };
    }

    @Test void segundaChamadaNaoUsaAFonte() throws Exception {
        FakeSource f = fake("1");
        CachingSource c = new CachingSource(f, cache, Duration.ofDays(30));
        var first = c.annotate(List.of(a, b));
        var second = c.annotate(List.of(a, b));
        assertThat(f.calls()).isEqualTo(1);
        assertThat(second).isEqualTo(first);
        assertThat(second.get(a).get("f.sig").render()).isEqualTo("Pathogenic");
    }

    @Test void outraVersaoForcaNovaChamada() throws Exception {
        new CachingSource(fake("1"), cache, Duration.ofDays(30)).annotate(List.of(a));
        FakeSource v2 = fake("2");
        new CachingSource(v2, cache, Duration.ofDays(30)).annotate(List.of(a));
        assertThat(v2.calls()).isEqualTo(1);
    }

    @Test void ttlZeroForcaNovaChamada() throws Exception {
        FakeSource f = fake("1");
        CachingSource c = new CachingSource(f, cache, Duration.ZERO);
        c.annotate(List.of(a));
        c.annotate(List.of(a));
        assertThat(f.calls()).isEqualTo(2);
    }

    @Test void erroNaoECacheado() throws Exception {
        FakeSource f = new FakeSource(Map.of(), fields) {
            @Override public Map<VariantKey, Map<String, AnnotationValue>> annotate(List<VariantKey> batch) {
                super.annotate(batch);
                Map<VariantKey, Map<String, AnnotationValue>> m = new LinkedHashMap<>();
                for (VariantKey k : batch) m.put(k, Map.of("f.sig", AnnotationValue.error("timeout")));
                return m;
            }
        };
        CachingSource c = new CachingSource(f, cache, Duration.ofDays(30));
        c.annotate(List.of(a));
        c.annotate(List.of(a));
        assertThat(f.calls()).isEqualTo(2);
    }
}
