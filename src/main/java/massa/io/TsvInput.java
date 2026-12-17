package massa.io;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.regex.Pattern;
import massa.core.Contigs;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.core.VariantNormalizer;
import massa.pipeline.VariantInput;
import massa.store.VariantRow;

/**
 * Le um TSV (ou CSV) com cabecalho obrigatorio chrom, pos, ref, alt e id opcional, em qualquer
 * ordem. pos e 1-based. Linha com erro vai para InputStats e a leitura continua.
 */
public final class TsvInput implements VariantInput {
    static final List<String> REQUIRED = List.of("chrom", "pos", "ref", "alt");
    private static final Pattern ALLELE = Pattern.compile("[ACGTNacgtn]+");

    private final Path file;
    private final GenomeBuild build;
    private final VariantNormalizer normalizer;
    private final BufferedReader reader;
    private final String sep;
    private final Map<String, Integer> col = new HashMap<>();
    private final InputStats stats = new InputStats();
    private int lineNo = 1;

    public TsvInput(Path file, GenomeBuild build, VariantNormalizer n) throws IOException {
        if (build == null) throw new IllegalArgumentException("Informe --assembly para entrada TSV");
        this.file = file;
        this.build = build;
        this.normalizer = n;
        this.reader = Files.newBufferedReader(file, StandardCharsets.UTF_8);
        try {
            String header = reader.readLine();
            if (header == null) throw new IllegalArgumentException(file.getFileName() + " esta vazio");
            this.sep = header.contains("\t") ? "\t" : ",";
            String[] h = header.split(Pattern.quote(sep), -1);
            for (int i = 0; i < h.length; i++) col.putIfAbsent(h[i].trim().toLowerCase(Locale.ROOT), i);
            if (!col.keySet().containsAll(REQUIRED)) {
                throw new IllegalArgumentException("Cabecalho invalido em " + file.getFileName()
                        + ": esperadas as colunas chrom, pos, ref, alt (id opcional)");
            }
        } catch (IOException | RuntimeException e) {
            reader.close();
            throw e;
        }
    }

    public InputStats stats() { return stats; }

    public GenomeBuild build() { return build; }

    @Override public String describe() { return "TSV " + file.getFileName(); }

    @Override
    public Iterator<VariantRow> iterator() {
        return new Iterator<>() {
            private VariantRow next;

            @Override public boolean hasNext() {
                try {
                    String line;
                    while (next == null && (line = reader.readLine()) != null) {
                        lineNo++;
                        if (line.isBlank()) continue;
                        stats.records++;
                        next = parse(line);
                    }
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                return next != null;
            }

            @Override public VariantRow next() {
                if (!hasNext()) throw new NoSuchElementException();
                VariantRow r = next;
                next = null;
                return r;
            }
        };
    }

    private VariantRow parse(String line) {
        String[] f = line.split(Pattern.quote(sep), -1);
        try {
            String chrom = cell(f, "chrom");
            String ref = cell(f, "ref");
            String alt = cell(f, "alt");
            int pos;
            try {
                pos = Integer.parseInt(cell(f, "pos"));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("pos nao e um inteiro: " + cell(f, "pos"));
            }
            if (pos < 1) throw new IllegalArgumentException("pos deve ser >= 1");
            if (!ALLELE.matcher(ref).matches() || !ALLELE.matcher(alt).matches()) {
                throw new IllegalArgumentException("alelo invalido: " + ref + ">" + alt);
            }
            String contig = Contigs.normalize(chrom);
            VariantKey k = normalizer.normalize(build, contig, pos, ref, alt);
            String id = col.containsKey("id") ? cell(f, "id") : null;
            stats.rows++;
            return new VariantRow(k, id == null || id.isEmpty() || id.equals(".") ? null : id, null, null, null);
        } catch (RuntimeException e) {
            stats.lineErrors++;
            stats.message("linha " + lineNo + ": " + e.getMessage());
            return null;
        }
    }

    private String cell(String[] f, String name) {
        int i = col.get(name);
        if (i >= f.length) throw new IllegalArgumentException("faltou a coluna " + name);
        return f[i].trim();
    }

    @Override
    public void close() throws IOException {
        reader.close();
    }
}
