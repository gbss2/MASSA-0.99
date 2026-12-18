package massa.source.file;

import htsjdk.samtools.SAMSequenceDictionary;
import htsjdk.samtools.SAMSequenceRecord;
import htsjdk.samtools.util.CloseableIterator;
import htsjdk.variant.variantcontext.Allele;
import htsjdk.variant.variantcontext.VariantContext;
import htsjdk.variant.vcf.VCFFileReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import massa.core.AnnotationValue;
import massa.core.Contigs;
import massa.core.GenomeBuild;
import massa.core.NeedsReferenceException;
import massa.core.VariantKey;
import massa.core.VariantNormalizer;
import massa.source.AnnotationSource;
import massa.source.SourceException;

/**
 * Fonte generica sobre um VCF bgzip + tabix: consulta por janela, normaliza cada ALT do arquivo
 * e compara com a chave pedida. Nada e carregado inteiro em memoria.
 */
public abstract class TabixVcfSource implements AnnotationSource {
    static final int WINDOW = 50;

    protected final VCFFileReader reader;
    protected final GenomeBuild build;
    private final VariantNormalizer normalizer;
    private final boolean chrPrefix;

    protected TabixVcfSource(Path vcfGz, GenomeBuild build, VariantNormalizer normalizer) {
        this.reader = new VCFFileReader(vcfGz, true);
        this.build = build;
        this.normalizer = normalizer;
        this.chrPrefix = detectChrPrefix(reader);
    }

    private static boolean detectChrPrefix(VCFFileReader r) {
        SAMSequenceDictionary dict = r.getFileHeader().getSequenceDictionary();
        if (dict != null && !dict.isEmpty()) {
            SAMSequenceRecord first = dict.getSequences().get(0);
            return first.getSequenceName().startsWith("chr");
        }
        try (CloseableIterator<VariantContext> it = r.iterator()) {
            return it.hasNext() && it.next().getContig().startsWith("chr");
        }
    }

    /** Nome do contig como esta escrito no arquivo. */
    protected String fileContig(String contig) {
        if (!chrPrefix) return contig;
        return contig.equals("MT") ? "chrM" : "chr" + contig;
    }

    @Override public Set<GenomeBuild> supportedBuilds() { return Set.of(build); }

    /** Campos da fonte para o ALT de indice altIndex (0 = primeiro ALT) do registro. */
    protected abstract Map<String, AnnotationValue> extract(VariantContext vc, int altIndex);

    @Override
    public Map<VariantKey, Map<String, AnnotationValue>> annotate(List<VariantKey> batch) throws SourceException {
        List<VariantKey> sorted = new ArrayList<>(batch);
        java.util.Collections.sort(sorted);
        Map<VariantKey, Map<String, AnnotationValue>> found = new LinkedHashMap<>();
        try {
            for (VariantKey k : sorted) {
                if (found.containsKey(k)) continue;
                Map<String, AnnotationValue> row = lookup(k);
                found.put(k, row != null ? row : allAbsent());
            }
        } catch (RuntimeException e) {
            throw new SourceException("falha ao ler " + info().name() + ": " + e.getMessage(), e);
        }
        Map<VariantKey, Map<String, AnnotationValue>> out = new LinkedHashMap<>();
        for (VariantKey k : batch) out.put(k, found.get(k));
        return out;
    }

    private Map<String, AnnotationValue> lookup(VariantKey k) {
        if (k.build() != build) return null;
        int start = Math.max(1, k.pos() - WINDOW);
        try (CloseableIterator<VariantContext> it = reader.query(fileContig(k.contig()), start, k.pos() + WINDOW)) {
            while (it.hasNext()) {
                VariantContext vc = it.next();
                String contig = Contigs.normalize(vc.getContig());
                String ref = vc.getReference().getBaseString();
                List<Allele> alts = vc.getAlternateAlleles();
                for (int i = 0; i < alts.size(); i++) {
                    Allele alt = alts.get(i);
                    if (alt.isSymbolic() || alt.isNoCall() || alt.getDisplayString().equals("*")) continue;
                    VariantKey candidate;
                    try {
                        candidate = normalizer.normalize(build, contig, vc.getStart(), ref, alt.getBaseString());
                    } catch (NeedsReferenceException | IllegalArgumentException e) {
                        continue; // registro que nao da para normalizar nao casa com nada
                    }
                    if (candidate.equals(k)) return extract(vc, i);
                }
            }
        }
        return null;
    }

    protected Map<String, AnnotationValue> allAbsent() {
        Map<String, AnnotationValue> m = new LinkedHashMap<>();
        for (String f : fields()) m.put(f, AnnotationValue.absent());
        return m;
    }

    /** Valor de INFO como texto; listas sao unidas por virgula; vazio ou "." vira absent. */
    protected static AnnotationValue info(VariantContext vc, String key) {
        Object v = vc.getAttribute(key);
        if (v == null) return AnnotationValue.absent();
        String s = v instanceof List<?> l ? String.join(",", l.stream().map(String::valueOf).toList()) : String.valueOf(v);
        if (s.isEmpty() || s.equals(".")) return AnnotationValue.absent();
        return AnnotationValue.present(s);
    }

    @Override
    public void close() {
        reader.close();
    }
}
