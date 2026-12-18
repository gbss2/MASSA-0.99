package massa.gene;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.pipeline.DerivedSource;
import massa.source.AccessMode;
import massa.source.SourceInfo;

/** Dados do gene (HGNC) a partir do gene escolhido pelo VEP (vep.gene_id). */
public final class HgncSource implements DerivedSource {
    static final List<String> FIELDS = List.of("hgnc.id", "hgnc.symbol", "hgnc.name", "hgnc.locus_group", "hgnc.omim_id");
    private final HgncTable table;
    private final SourceInfo info;

    public HgncSource(HgncTable table, LocalDate dateOrNull) {
        this.table = table;
        this.info = new SourceInfo("hgnc", dateOrNull == null ? "." : dateOrNull.toString(), dateOrNull, AccessMode.FILE,
                "CC0 (HGNC)", "https://www.genenames.org/download/");
    }

    public static HgncSource open(Path json) throws IOException {
        LocalDate d = LocalDate.ofInstant(Files.getLastModifiedTime(json).toInstant(), ZoneOffset.UTC);
        return new HgncSource(HgncTable.load(json), d);
    }

    public HgncTable table() { return table; }

    @Override public SourceInfo info() { return info; }

    @Override public Set<GenomeBuild> supportedBuilds() { return Set.of(GenomeBuild.values()); }

    @Override public List<String> fields() { return FIELDS; }

    @Override public List<String> requires() { return List.of("vep.gene_id"); }

    @Override
    public Map<VariantKey, Map<String, AnnotationValue>> derive(List<VariantKey> batch,
                                                                Map<VariantKey, Map<String, AnnotationValue>> upstream) {
        Map<VariantKey, Map<String, AnnotationValue>> out = new LinkedHashMap<>();
        for (VariantKey k : batch) {
            AnnotationValue gid = upstream.getOrDefault(k, Map.of()).get("vep.gene_id");
            Map<String, AnnotationValue> m = new LinkedHashMap<>();
            if (gid == null || gid.status() != AnnotationValue.Status.PRESENT) {
                for (String f : FIELDS) m.put(f, AnnotationValue.notQueried());
            } else {
                Optional<GeneRecord> g = table.byEnsembl(gid.value());
                m.put("hgnc.id", g.map(x -> v(x.hgncId())).orElse(AnnotationValue.absent()));
                m.put("hgnc.symbol", g.map(x -> v(x.symbol())).orElse(AnnotationValue.absent()));
                m.put("hgnc.name", g.map(x -> v(x.name())).orElse(AnnotationValue.absent()));
                m.put("hgnc.locus_group", g.map(x -> v(x.locusGroup())).orElse(AnnotationValue.absent()));
                m.put("hgnc.omim_id", g.map(x -> v(String.join(",", x.omimIds()))).orElse(AnnotationValue.absent()));
            }
            out.put(k, m);
        }
        return out;
    }

    private static AnnotationValue v(String s) {
        return s == null || s.isEmpty() ? AnnotationValue.absent() : AnnotationValue.present(s);
    }
}
