package massa.source;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import massa.core.AnnotationValue;
import massa.core.AnnotationValue.Status;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.store.AnnotationCache;

/**
 * Envolve uma fonte com o cache persistente: so chama a fonte para as chaves que faltam.
 * Linhas com ERROR (ou NOT_QUERIED) nunca sao gravadas no cache.
 */
public final class CachingSource implements AnnotationSource {
    /** TTL padrao para fontes de API; fontes FILE nao devem usar cache. */
    public static final Duration API_TTL = Duration.ofDays(30);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final AnnotationSource delegate;
    private final AnnotationCache cache;
    private final Duration ttl;

    public CachingSource(AnnotationSource delegate, AnnotationCache cache, Duration ttl) {
        this.delegate = delegate;
        this.cache = cache;
        this.ttl = ttl;
    }

    @Override public SourceInfo info() { return delegate.info(); }

    @Override public Set<GenomeBuild> supportedBuilds() { return delegate.supportedBuilds(); }

    @Override public List<String> fields() { return delegate.fields(); }

    @Override public int maxBatchSize() { return delegate.maxBatchSize(); }

    @Override
    public Map<VariantKey, Map<String, AnnotationValue>> annotate(List<VariantKey> batch) throws SourceException {
        SourceInfo info = delegate.info();
        Map<VariantKey, String> hits;
        try {
            hits = cache.getAll(info.name(), info.version(), batch, ttl);
        } catch (SQLException e) {
            throw new SourceException("falha ao ler o cache de " + info.name(), e);
        }
        Map<VariantKey, Map<String, AnnotationValue>> out = new HashMap<>();
        List<VariantKey> misses = new ArrayList<>();
        for (VariantKey k : batch) {
            String json = hits.get(k);
            if (json == null) {
                misses.add(k);
            } else {
                out.put(k, decode(json));
            }
        }
        if (!misses.isEmpty()) {
            Map<VariantKey, Map<String, AnnotationValue>> fresh = delegate.annotate(misses);
            Map<VariantKey, String> toStore = new HashMap<>();
            for (var e : fresh.entrySet()) {
                out.put(e.getKey(), e.getValue());
                if (cacheable(e.getValue())) toStore.put(e.getKey(), encode(e.getValue()));
            }
            try {
                cache.putAll(info.name(), info.version(), toStore);
            } catch (SQLException e) {
                throw new SourceException("falha ao gravar o cache de " + info.name(), e);
            }
        }
        Map<VariantKey, Map<String, AnnotationValue>> ordered = new LinkedHashMap<>();
        for (VariantKey k : batch) if (out.containsKey(k)) ordered.put(k, out.get(k));
        return ordered;
    }

    private static boolean cacheable(Map<String, AnnotationValue> row) {
        for (AnnotationValue v : row.values()) {
            if (v.status() == Status.ERROR || v.status() == Status.NOT_QUERIED) return false;
        }
        return true;
    }

    String encode(Map<String, AnnotationValue> row) {
        ObjectNode root = MAPPER.createObjectNode();
        for (var e : row.entrySet()) {
            ObjectNode f = root.putObject(e.getKey());
            f.put("s", e.getValue().status().name());
            if (e.getValue().value() != null) f.put("v", e.getValue().value());
        }
        return root.toString();
    }

    /** Campo ausente do payload (incluindo '{}') vale absent(). */
    Map<String, AnnotationValue> decode(String json) throws SourceException {
        JsonNode root;
        try {
            root = MAPPER.readTree(json);
        } catch (IOException e) {
            throw new SourceException("cache corrompido para " + delegate.info().name(), e);
        }
        Map<String, AnnotationValue> row = new LinkedHashMap<>();
        for (String f : fields()) {
            JsonNode n = root.get(f);
            if (n == null || !"PRESENT".equals(n.path("s").asText())) {
                row.put(f, AnnotationValue.absent());
            } else {
                row.put(f, AnnotationValue.present(n.path("v").asText()));
            }
        }
        return row;
    }

    @Override
    public void close() {
        delegate.close();
    }
}
