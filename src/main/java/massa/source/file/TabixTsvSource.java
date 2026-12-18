package massa.source.file;

import htsjdk.tribble.readers.TabixReader;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.source.AnnotationSource;
import massa.source.SourceException;

/**
 * Fonte generica sobre um TSV bgzip + tabix com colunas de cromossomo, posicao, REF e ALT
 * (indices 0-based). Aceita contigs com e sem "chr". As subclasses transformam as linhas
 * que casam com a variante em campos.
 */
public abstract class TabixTsvSource implements AnnotationSource {
    protected final GenomeBuild build;
    private final TabixReader reader;
    private final int chromCol;
    private final int posCol;
    private final int refCol;
    private final int altCol;
    private final boolean snvOnly;
    private final boolean chrPrefix;

    protected TabixTsvSource(Path gz, GenomeBuild build, int chromCol, int posCol, int refCol, int altCol, boolean snvOnly)
            throws IOException {
        this.reader = new TabixReader(gz.toString());
        this.build = build;
        this.chromCol = chromCol;
        this.posCol = posCol;
        this.refCol = refCol;
        this.altCol = altCol;
        this.snvOnly = snvOnly;
        this.chrPrefix = reader.getChromosomes().stream().anyMatch(c -> c.startsWith("chr"));
    }

    protected String fileContig(String contig) {
        if (!chrPrefix) return contig;
        return contig.equals("MT") ? "chrM" : "chr" + contig;
    }

    @Override public Set<GenomeBuild> supportedBuilds() { return Set.of(build); }

    /** Campos a partir das linhas (ja separadas por tab) que casam com a variante; nunca vazia. */
    protected abstract Map<String, AnnotationValue> extract(List<String[]> rows);

    @Override
    public Map<VariantKey, Map<String, AnnotationValue>> annotate(List<VariantKey> batch) throws SourceException {
        Map<VariantKey, Map<String, AnnotationValue>> out = new LinkedHashMap<>();
        try {
            for (VariantKey k : batch) {
                if (!out.containsKey(k)) out.put(k, lookup(k));
            }
        } catch (IOException | RuntimeException e) {
            throw new SourceException("falha ao ler " + info().name() + ": " + e.getMessage(), e);
        }
        return out;
    }

    private Map<String, AnnotationValue> lookup(VariantKey k) throws IOException {
        if (k.build() != build) return all(AnnotationValue.notQueried());
        if (snvOnly && (k.ref().length() != 1 || k.alt().length() != 1)) return all(AnnotationValue.notQueried());
        String contig = fileContig(k.contig());
        if (!reader.getChromosomes().contains(contig)) return all(AnnotationValue.absent());
        List<String[]> rows = new ArrayList<>();
        int need = Math.max(Math.max(chromCol, posCol), Math.max(refCol, altCol));
        // janela de 1 base para cada lado: a convencao de inicio do TabixReader difere entre metodos; o filtro abaixo e exato
        TabixReader.Iterator it = reader.query(contig, Math.max(0, k.pos() - 1), k.pos() + 1);
        String line;
        while (it != null && (line = it.next()) != null) {
            String[] f = line.split("\t", -1);
            if (f.length <= need) continue;
            if (Integer.parseInt(f[posCol].trim()) == k.pos() && f[refCol].equals(k.ref()) && f[altCol].equals(k.alt())) {
                rows.add(f);
            }
        }
        return rows.isEmpty() ? all(AnnotationValue.absent()) : extract(rows);
    }

    protected Map<String, AnnotationValue> all(AnnotationValue v) {
        Map<String, AnnotationValue> m = new LinkedHashMap<>();
        for (String f : fields()) m.put(f, v);
        return m;
    }

    /** Linha de maior valor numerico na coluna col (valores invalidos contam como menor). */
    protected static String[] maxBy(List<String[]> rows, int col) {
        String[] best = rows.get(0);
        double bestV = parse(best[col]);
        for (String[] r : rows) {
            double v = parse(r[col]);
            if (v > bestV) {
                best = r;
                bestV = v;
            }
        }
        return best;
    }

    private static double parse(String s) {
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return Double.NEGATIVE_INFINITY;
        }
    }

    protected static AnnotationValue cell(String s) {
        return s == null || s.isBlank() || s.equals(".") ? AnnotationValue.absent() : AnnotationValue.present(s.trim());
    }

    @Override
    public void close() {
        reader.close();
    }
}
