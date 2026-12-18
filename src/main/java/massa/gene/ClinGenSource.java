package massa.gene;

import com.fasterxml.jackson.databind.MappingIterator;
import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.dataformat.csv.CsvParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.pipeline.DerivedSource;
import massa.source.AccessMode;
import massa.source.SourceException;
import massa.source.SourceInfo;

/**
 * ClinGen: validade gene-doenca e sensibilidade a dosagem, dos CSVs baixados pelo usuario em
 * search.clinicalgenome.org. Derivada de vep.gene.
 */
public final class ClinGenSource implements DerivedSource {
    static final List<String> FIELDS = List.of("clingen.best_validity", "clingen.moi", "clingen.hi_score", "clingen.diseases");
    /** Da mais forte para a mais fraca. */
    static final List<String> VALIDITY_ORDER = List.of("Definitive", "Strong", "Moderate", "Limited", "Disputed",
            "Refuted", "No Known Disease Relationship");
    private static final Set<String> MOI_FROM = Set.of("Definitive", "Strong", "Moderate");
    private static final int MAX_DISEASES = 5;

    record Curation(String disease, String moi, String classification) {}

    private final Map<String, List<Curation>> validity = new HashMap<>();
    private final Map<String, String> hiScore = new HashMap<>();
    private final SourceInfo info;

    public ClinGenSource(Path validityCsv, Path dosageCsv) throws IOException, SourceException {
        for (Map<String, String> r : rows(validityCsv, List.of("GENE SYMBOL", "DISEASE LABEL", "MOI", "CLASSIFICATION"))) {
            validity.computeIfAbsent(key(r.get("GENE SYMBOL")), x -> new ArrayList<>())
                    .add(new Curation(r.get("DISEASE LABEL"), r.get("MOI"), r.get("CLASSIFICATION")));
        }
        for (Map<String, String> r : rows(dosageCsv, List.of("GENE SYMBOL", "HAPLOINSUFFICIENCY", "TRIPLOSENSITIVITY"))) {
            String hi = hiScore(r.get("HAPLOINSUFFICIENCY"));
            if (hi != null) hiScore.put(key(r.get("GENE SYMBOL")), hi);
        }
        LocalDate d = LocalDate.ofInstant(Files.getLastModifiedTime(validityCsv).toInstant(), ZoneOffset.UTC);
        this.info = new SourceInfo("clingen", d.toString(), d, AccessMode.FILE, "ClinGen CC0 (conferir)",
                "https://search.clinicalgenome.org/kb/downloads");
    }

    private static String key(String s) { return s == null ? "" : s.trim().toUpperCase(Locale.ROOT); }

    /** Linhas do CSV a partir do cabecalho que comeca com GENE SYMBOL; separadores "+++" sao pulados. */
    static List<Map<String, String>> rows(Path csv, List<String> required) throws IOException, SourceException {
        CsvMapper mapper = new CsvMapper();
        mapper.enable(CsvParser.Feature.WRAP_AS_ARRAY);
        mapper.enable(CsvParser.Feature.SKIP_EMPTY_LINES);
        List<Map<String, String>> out = new ArrayList<>();
        List<String> header = null;
        try (MappingIterator<String[]> it = mapper.readerFor(String[].class).readValues(csv.toFile())) {
            while (it.hasNext()) {
                String[] r = it.next();
                if (r.length == 0 || r[0].startsWith("+++")) continue;
                if (header == null) {
                    if (r[0].trim().equalsIgnoreCase("GENE SYMBOL")) {
                        header = new ArrayList<>();
                        for (String h : r) header.add(h.trim().toUpperCase(Locale.ROOT));
                        for (String c : required) {
                            if (!header.contains(c)) {
                                throw new SourceException(csv.getFileName() + " sem a coluna '" + c + "'. Colunas: " + String.join(", ", header));
                            }
                        }
                    }
                    continue;
                }
                Map<String, String> m = new HashMap<>();
                for (int i = 0; i < header.size() && i < r.length; i++) m.put(header.get(i), r[i].trim());
                out.add(m);
            }
        }
        if (header == null) throw new SourceException(csv.getFileName() + " sem a linha de cabecalho GENE SYMBOL");
        return out;
    }

    /** Escore de haploinsuficiencia do ClinGen; aceita o numero ou o texto da curadoria. */
    static String hiScore(String s) {
        if (s == null || s.isBlank()) return null;
        String t = s.trim().toLowerCase(Locale.ROOT);
        if (t.matches("\\d+")) return t;
        if (t.startsWith("sufficient evidence")) return "3";
        if (t.startsWith("emerging evidence") || t.startsWith("some evidence")) return "2";
        if (t.startsWith("little evidence")) return "1";
        if (t.startsWith("no evidence")) return "0";
        if (t.contains("autosomal recessive")) return "30";
        if (t.contains("unlikely")) return "40";
        return null;
    }

    @Override public SourceInfo info() { return info; }

    @Override public Set<GenomeBuild> supportedBuilds() { return Set.of(GenomeBuild.values()); }

    @Override public List<String> fields() { return FIELDS; }

    @Override public List<String> requires() { return List.of("vep.gene"); }

    @Override
    public Map<VariantKey, Map<String, AnnotationValue>> derive(List<VariantKey> batch,
                                                                Map<VariantKey, Map<String, AnnotationValue>> upstream) {
        Map<VariantKey, Map<String, AnnotationValue>> out = new LinkedHashMap<>();
        for (VariantKey k : batch) {
            AnnotationValue gene = upstream.getOrDefault(k, Map.of()).get("vep.gene");
            Map<String, AnnotationValue> m = new LinkedHashMap<>();
            if (gene == null || gene.status() != AnnotationValue.Status.PRESENT) {
                for (String f : FIELDS) m.put(f, AnnotationValue.notQueried());
                out.put(k, m);
                continue;
            }
            String g = key(gene.value());
            List<Curation> cs = validity.getOrDefault(g, List.of());
            String best = null;
            Set<String> moi = new LinkedHashSet<>();
            Set<String> diseases = new LinkedHashSet<>();
            for (Curation c : cs) {
                int rank = VALIDITY_ORDER.indexOf(c.classification());
                if (rank >= 0 && (best == null || rank < VALIDITY_ORDER.indexOf(best))) best = c.classification();
                if (MOI_FROM.contains(c.classification()) && c.moi() != null && !c.moi().isEmpty()) moi.add(c.moi());
                if (c.disease() != null && !c.disease().isEmpty() && diseases.size() < MAX_DISEASES) diseases.add(c.disease());
            }
            m.put("clingen.best_validity", best == null ? AnnotationValue.absent() : AnnotationValue.present(best));
            m.put("clingen.moi", moi.isEmpty() ? AnnotationValue.absent() : AnnotationValue.present(String.join(",", moi)));
            String hi = hiScore.get(g);
            m.put("clingen.hi_score", hi == null ? AnnotationValue.absent() : AnnotationValue.present(hi));
            m.put("clingen.diseases", diseases.isEmpty() ? AnnotationValue.absent() : AnnotationValue.present(String.join("|", diseases)));
            out.put(k, m);
        }
        return out;
    }
}
