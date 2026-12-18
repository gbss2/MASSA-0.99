package massa.source.file;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.source.AccessMode;
import massa.source.SourceInfo;

/** AlphaMissense (Cheng et al. 2023): escore de patogenicidade de missense, so SNVs. */
public final class AlphaMissenseSource extends TabixTsvSource {
    static final List<String> FIELDS = List.of("alphamissense.score", "alphamissense.class",
            "alphamissense.transcript", "alphamissense.protein_variant");
    private final SourceInfo info;

    public AlphaMissenseSource(Path gz, GenomeBuild build) throws IOException {
        super(gz, build, 0, 1, 2, 3, true);
        this.info = new SourceInfo("alphamissense", "2023-09 (Zenodo 10813168 v3)", null, AccessMode.FILE,
                "CC BY 4.0", "https://zenodo.org/records/10813168");
    }

    @Override public SourceInfo info() { return info; }

    @Override public List<String> fields() { return FIELDS; }

    /** Varios transcritos para a mesma variante: fica o de maior escore. */
    @Override
    protected Map<String, AnnotationValue> extract(List<String[]> rows) {
        String[] r = maxBy(rows, 8);
        Map<String, AnnotationValue> m = new LinkedHashMap<>();
        m.put("alphamissense.score", cell(r[8]));
        m.put("alphamissense.class", cell(r.length > 9 ? r[9] : null));
        m.put("alphamissense.transcript", cell(r[6]));
        m.put("alphamissense.protein_variant", cell(r[7]));
        return m;
    }
}
