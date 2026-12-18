package massa.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import massa.core.GenomeBuild;
import massa.core.VariantNormalizer;
import massa.source.api.FakeHttp;
import massa.store.AnnotationCache;
import massa.store.MassaStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SourceRegistryTest {
    @Test
    void apiExigeAllowOnlineEUsaCache(@TempDir Path dir) throws Exception {
        FakeHttp h = new FakeHttp();
        h.gets.put("https://rest.ensembl.org/info/data?content-type=application/json", "{\"releases\":[115]}");
        try (MassaStore s = MassaStore.open(dir.resolve("t.duckdb"))) {
            SourceRegistry r = SourceRegistry.defaults();
            var off = new SourceRegistry.Context(dir, GenomeBuild.GRCH38, new VariantNormalizer(null), h, new AnnotationCache(s), false);
            assertThatThrownBy(() -> r.create(List.of("vep"), off))
                    .hasMessage("A fonte 'vep' envia variantes a um servico externo. Use --allow-online.");
            assertThatThrownBy(() -> r.create(List.of("nada"), off)).hasMessageContaining("fonte desconhecida");
            var on = new SourceRegistry.Context(dir, GenomeBuild.GRCH38, new VariantNormalizer(null), h, new AnnotationCache(s), true);
            List<AnnotationSource> srcs = r.create(List.of("vep"), on);
            assertThat(srcs).singleElement().isInstanceOf(CachingSource.class);
            assertThat(srcs.get(0).info().name()).isEqualTo("vep");
        }
    }
}
