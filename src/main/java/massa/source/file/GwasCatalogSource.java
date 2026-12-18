package massa.source.file;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.pipeline.AnnotationPipeline;
import massa.pipeline.DerivedSource;
import massa.source.AccessMode;
import massa.source.SourceException;
import massa.source.SourceInfo;

/**
 * GWAS Catalog (associacoes, arquivo "alternative"), em memoria por SNP_ID_CURRENT. Derivada do
 * rsID: o id da entrada ou myvariant.rsid. A associacao e do rsID (locus), nao necessariamente do
 * alelo anotado.
 */
public final class GwasCatalogSource implements DerivedSource {
    static final List<String> FIELDS = List.of("gwas.n_associations", "gwas.traits", "gwas.min_pvalue", "gwas.pmids");
    static final List<String> COLUMNS = List.of("SNP_ID_CURRENT", "DISEASE/TRAIT", "P-VALUE", "PUBMEDID",
            "STRONGEST SNP-RISK ALLELE", "MAPPED_TRAIT_URI");
    private static final int MAX_LIST = 10;

    record Assoc(String trait, double p, String pvalueText, String pmid) {}

    private final Map<String, List<Assoc>> byRs = new HashMap<>();
    private final SourceInfo info;

    public GwasCatalogSource(Path tsv) throws IOException, SourceException {
        try (BufferedReader r = Files.newBufferedReader(tsv, StandardCharsets.UTF_8)) {
            String header = r.readLine();
            if (header == null) throw new SourceException("GWAS Catalog vazio: " + tsv.getFileName());
            List<String> cols = List.of(header.split("\t", -1));
            Map<String, Integer> idx = new HashMap<>();
            for (String c : COLUMNS) {
                int i = cols.indexOf(c);
                if (i < 0) {
                    throw new SourceException("GWAS Catalog sem a coluna '" + c + "'. Colunas encontradas: " + String.join(", ", cols));
                }
                idx.put(c, i);
            }
            String line;
            while ((line = r.readLine()) != null) {
                String[] f = line.split("\t", -1);
                if (f.length < cols.size()) continue;
                String id = f[idx.get("SNP_ID_CURRENT")].trim();
                if (id.isEmpty()) continue;
                String pText = f[idx.get("P-VALUE")].trim();
                double p;
                try {
                    p = Double.parseDouble(pText);
                } catch (NumberFormatException e) {
                    p = Double.POSITIVE_INFINITY;
                }
                byRs.computeIfAbsent("rs" + id, x -> new ArrayList<>())
                        .add(new Assoc(f[idx.get("DISEASE/TRAIT")].trim(), p, pText, f[idx.get("PUBMEDID")].trim()));
            }
        }
        LocalDate d = LocalDate.ofInstant(Files.getLastModifiedTime(tsv).toInstant(), ZoneOffset.UTC);
        this.info = new SourceInfo("gwas", d.toString(), d, AccessMode.FILE,
                "EBI terms of use; associacao e do rsID (locus), nao necessariamente do alelo anotado",
                "https://www.ebi.ac.uk/gwas/docs/file-downloads");
    }

    @Override public SourceInfo info() { return info; }

    @Override public Set<GenomeBuild> supportedBuilds() { return Set.of(GenomeBuild.values()); }

    @Override public List<String> fields() { return FIELDS; }

    @Override public List<String> requires() { return List.of(AnnotationPipeline.INPUT_ID, "myvariant.rsid"); }

    /** rsID da variante: o id da entrada se for rs..., senao o do MyVariant. */
    static String rsid(Map<String, AnnotationValue> row) {
        for (String f : List.of(AnnotationPipeline.INPUT_ID, "myvariant.rsid")) {
            AnnotationValue v = row.get(f);
            if (v != null && v.status() == AnnotationValue.Status.PRESENT) {
                for (String part : v.value().split("[;,]")) {
                    String s = part.trim();
                    if (s.matches("rs[0-9]+")) return s;
                }
            }
        }
        return null;
    }

    @Override
    public Map<VariantKey, Map<String, AnnotationValue>> derive(List<VariantKey> batch,
                                                                Map<VariantKey, Map<String, AnnotationValue>> upstream) {
        Map<VariantKey, Map<String, AnnotationValue>> out = new LinkedHashMap<>();
        for (VariantKey k : batch) {
            String rs = rsid(upstream.getOrDefault(k, Map.of()));
            Map<String, AnnotationValue> m = new LinkedHashMap<>();
            if (rs == null) {
                for (String f : FIELDS) m.put(f, AnnotationValue.notQueried());
            } else {
                List<Assoc> list = byRs.get(rs);
                if (list == null) {
                    for (String f : FIELDS) m.put(f, AnnotationValue.absent());
                } else {
                    List<Assoc> sorted = new ArrayList<>(list);
                    sorted.sort(Comparator.comparingDouble(Assoc::p));
                    Set<String> traits = new LinkedHashSet<>();
                    Set<String> pmids = new LinkedHashSet<>();
                    for (Assoc a : sorted) {
                        if (!a.trait().isEmpty() && traits.size() < MAX_LIST) traits.add(a.trait());
                        if (!a.pmid().isEmpty() && pmids.size() < MAX_LIST) pmids.add(a.pmid());
                    }
                    m.put("gwas.n_associations", AnnotationValue.present(String.valueOf(list.size())));
                    m.put("gwas.traits", traits.isEmpty() ? AnnotationValue.absent() : AnnotationValue.present(String.join("|", traits)));
                    m.put("gwas.min_pvalue", sorted.get(0).p() == Double.POSITIVE_INFINITY
                            ? AnnotationValue.absent() : AnnotationValue.present(sorted.get(0).pvalueText()));
                    m.put("gwas.pmids", pmids.isEmpty() ? AnnotationValue.absent() : AnnotationValue.present(String.join(",", pmids)));
                }
            }
            out.put(k, m);
        }
        return out;
    }
}
