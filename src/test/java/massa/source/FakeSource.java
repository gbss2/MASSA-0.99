package massa.source;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.core.VariantKey;

/** Fonte em memoria para testes: present para o que conhece, absent para o resto. */
public class FakeSource implements AnnotationSource {
    private final Map<VariantKey, Map<String, String>> data;
    private final List<String> fields;
    private final Set<GenomeBuild> builds;
    private int calls;

    public FakeSource(Map<VariantKey, Map<String, String>> data, List<String> fields) {
        this(data, fields, EnumSet.allOf(GenomeBuild.class));
    }

    public FakeSource(Map<VariantKey, Map<String, String>> data, List<String> fields, Set<GenomeBuild> builds) {
        this.data = Map.copyOf(data);
        this.fields = List.copyOf(fields);
        this.builds = Set.copyOf(builds);
    }

    @Override public SourceInfo info() {
        return new SourceInfo("fake", "1", LocalDate.of(2026, 1, 1), AccessMode.FILE, "test", "https://example.invalid");
    }

    @Override public Set<GenomeBuild> supportedBuilds() { return builds; }

    @Override public List<String> fields() { return fields; }

    public int calls() { return calls; }

    @Override
    public Map<VariantKey, Map<String, AnnotationValue>> annotate(List<VariantKey> batch) {
        calls++;
        Map<VariantKey, Map<String, AnnotationValue>> out = new LinkedHashMap<>();
        for (VariantKey k : new ArrayList<>(batch)) {
            Map<String, String> known = data.getOrDefault(k, Map.of());
            Map<String, AnnotationValue> row = new LinkedHashMap<>();
            for (String f : fields) {
                String v = known.get(f);
                row.put(f, v == null ? AnnotationValue.absent() : AnnotationValue.present(v));
            }
            out.put(k, row);
        }
        return out;
    }
}
