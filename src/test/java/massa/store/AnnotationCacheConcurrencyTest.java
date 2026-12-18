package massa.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import massa.core.VariantKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Duas fontes online usam o mesmo cache ao mesmo tempo (vep + myvariant): leitura e escrita nao podem colidir. */
class AnnotationCacheConcurrencyTest {
    @TempDir Path dir;

    @Test
    void leituraEEscritaSimultaneasNaoFalham() throws Exception {
        try (MassaStore store = MassaStore.open(dir.resolve("c.duckdb"))) {
            AnnotationCache cache = new AnnotationCache(store);
            List<VariantKey> keys = new ArrayList<>();
            for (int i = 1; i <= 200; i++) keys.add(VariantKey.parse("GRCh38:1:" + i + ":A:G"));
            ExecutorService pool = Executors.newFixedThreadPool(4);
            try {
                List<Future<?>> fs = new ArrayList<>();
                for (String src : List.of("a", "b", "c", "d")) {
                    fs.add(pool.submit(() -> {
                        for (int round = 0; round < 30; round++) {
                            cache.getAll(src, "v1", keys, Duration.ofDays(1));
                            Map<VariantKey, String> payload = new LinkedHashMap<>();
                            for (VariantKey k : keys) payload.put(k, "{\"r\":" + round + "}");
                            cache.putAll(src, "v1", payload);
                        }
                        return null;
                    }));
                }
                for (Future<?> f : fs) f.get(); // relanca qualquer SQLException das threads
            } finally {
                pool.shutdownNow();
            }
            assertThat(cache.getAll("d", "v1", keys, Duration.ofDays(1))).hasSize(200).containsValue("{\"r\":29}");
        }
    }
}
