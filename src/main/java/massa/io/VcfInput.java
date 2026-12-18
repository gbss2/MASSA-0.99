package massa.io;

import htsjdk.samtools.util.BlockCompressedInputStream;
import htsjdk.samtools.util.CloseableIterator;
import htsjdk.variant.variantcontext.Allele;
import htsjdk.variant.variantcontext.Genotype;
import htsjdk.variant.variantcontext.VariantContext;
import htsjdk.variant.vcf.VCFContigHeaderLine;
import htsjdk.variant.vcf.VCFFileReader;
import htsjdk.variant.vcf.VCFHeader;
import htsjdk.variant.vcf.VCFHeaderLine;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import massa.core.Contigs;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.core.VariantNormalizer;
import massa.pipeline.VariantInput;
import massa.store.VariantRow;

/**
 * Le VCF, VCF.gz ou BCF em streaming, sem exigir indice. Cada ALT vira uma VariantRow
 * normalizada; o genotipo e reescrito em relacao ao ALT dividido.
 */
public final class VcfInput implements VariantInput {
    private static final long LEN_1_GRCH38 = 248_956_422L;
    private static final long LEN_1_GRCH37 = 249_250_621L;

    private final Path file;
    private final VCFFileReader reader;
    private final GenomeBuild build;
    private final VariantNormalizer normalizer;
    private final String sample;
    private final List<String> pedSamples;
    private final InputStats stats = new InputStats();

    public VcfInput(Path file, GenomeBuild declaredOrNull, VariantNormalizer n, String sampleOrNull) {
        this(file, declaredOrNull, n, sampleOrNull, List.of());
    }

    /** pedSamples: amostras do pedigree cujos genotipos (GT, DP, GQ) sao guardados na tabela genotype. */
    public VcfInput(Path file, GenomeBuild declaredOrNull, VariantNormalizer n, String sampleOrNull, List<String> pedSamples) {
        this.file = file;
        this.reader = open(file);
        try {
            VCFHeader h = reader.getFileHeader();
            this.build = resolveBuild(h, declaredOrNull);
            checkContigLength(h, build);
            if (sampleOrNull != null && !h.getGenotypeSamples().contains(sampleOrNull)) {
                throw new IllegalArgumentException("Amostra '" + sampleOrNull + "' nao existe em " + file.getFileName());
            }
            this.sample = sampleOrNull != null ? sampleOrNull
                    : (h.getGenotypeSamples().isEmpty() ? null : h.getGenotypeSamples().get(0));
            for (String s : pedSamples) {
                if (!h.getGenotypeSamples().contains(s)) {
                    throw new IllegalArgumentException("Amostra do pedigree '" + s + "' nao existe em " + file.getFileName());
                }
            }
            this.pedSamples = List.copyOf(pedSamples);
        } catch (RuntimeException e) {
            reader.close();
            throw e;
        }
        this.normalizer = n;
    }

    static final String BCF22 = "BCF 2.2 nao suportado. Converta com: bcftools view -Oz -o saida.vcf.gz entrada.bcf";

    static VCFFileReader open(Path file) {
        if (isBcf22(file)) throw new IllegalArgumentException(BCF22);
        try {
            return new VCFFileReader(file, false);
        } catch (RuntimeException e) {
            String m = String.valueOf(e.getMessage());
            if (m.contains("BCF") && (m.contains("2.2") || m.toLowerCase(Locale.ROOT).contains("version"))) {
                throw new IllegalArgumentException(BCF22, e);
            }
            throw e;
        }
    }

    /**
     * O htsjdk 4.3 so le BCF 2.1 e, para 2.2, diz apenas que nao achou o cabecalho magico. Por isso
     * os 5 primeiros bytes (descomprimidos, se BGZF) sao conferidos antes de abrir.
     */
    static boolean isBcf22(Path file) {
        try (InputStream raw = new BufferedInputStream(Files.newInputStream(file))) {
            InputStream in = BlockCompressedInputStream.isValidFile(raw) ? new BlockCompressedInputStream(raw) : raw;
            byte[] m = in.readNBytes(5);
            return m.length == 5 && m[0] == 'B' && m[1] == 'C' && m[2] == 'F' && m[3] == 2 && m[4] == 2;
        } catch (IOException | RuntimeException e) {
            return false; // o leitor do htsjdk da o erro apropriado
        }
    }

    public GenomeBuild build() { return build; }

    public InputStats stats() { return stats; }

    @Override public String describe() { return "VCF " + file.getFileName(); }

    /** Build do cabecalho (##reference, ##assembly, atributo assembly de ##contig) conferido com o declarado. */
    static GenomeBuild resolveBuild(VCFHeader h, GenomeBuild declared) {
        GenomeBuild fromHeader = null;
        String raw = null;
        for (String key : List.of("reference", "assembly")) {
            for (VCFHeaderLine l : h.getOtherHeaderLines()) {
                if (fromHeader == null && l.getKey().equalsIgnoreCase(key)) {
                    fromHeader = detect(l.getValue());
                    raw = l.getValue();
                }
            }
        }
        if (fromHeader == null) {
            for (VCFContigHeaderLine c : h.getContigLines()) {
                String a = c.getGenericFields().get("assembly");
                if (fromHeader == null && a != null) {
                    fromHeader = detect(a);
                    raw = a;
                }
            }
        }
        if (fromHeader != null && declared != null && fromHeader != declared) {
            throw new IllegalArgumentException("Build declarado (" + declared.label() + ") difere do cabecalho (" + raw + ")");
        }
        if (fromHeader == null && declared == null) throw new IllegalArgumentException("Informe --assembly");
        return fromHeader != null ? fromHeader : declared;
    }

    private static GenomeBuild detect(String v) {
        if (v == null) return null;
        String s = v.toLowerCase(Locale.ROOT);
        if (s.contains("grch38") || s.contains("hg38")) return GenomeBuild.GRCH38;
        if (s.contains("grch37") || s.contains("hg19") || s.contains("b37")) return GenomeBuild.GRCH37;
        return null;
    }

    static void checkContigLength(VCFHeader h, GenomeBuild b) {
        long expected = b == GenomeBuild.GRCH38 ? LEN_1_GRCH38 : LEN_1_GRCH37;
        for (VCFContigHeaderLine c : h.getContigLines()) {
            String id = c.getID();
            String len = c.getGenericFields().get("length");
            if ((id.equals("1") || id.equals("chr1")) && len != null && Long.parseLong(len) != expected) {
                throw new IllegalArgumentException("Contig " + id + " tem comprimento " + len + ", mas no "
                        + b.label() + " tem " + expected + ". Confira o build.");
            }
        }
    }

    @Override
    public Iterator<VariantRow> iterator() {
        CloseableIterator<VariantContext> it = reader.iterator();
        return new Iterator<>() {
            private final Deque<VariantRow> buf = new ArrayDeque<>();

            @Override public boolean hasNext() {
                while (buf.isEmpty() && it.hasNext()) expand(it.next(), buf);
                return !buf.isEmpty();
            }

            @Override public VariantRow next() {
                if (!hasNext()) throw new NoSuchElementException();
                return buf.poll();
            }
        };
    }

    private void expand(VariantContext vc, Deque<VariantRow> out) {
        stats.records++;
        String contig = Contigs.normalize(vc.getContig());
        if (!Contigs.isPrimary(contig)) {
            stats.skippedContig++;
            return;
        }
        List<Allele> alts = vc.getAlternateAlleles();
        if (alts.size() == 1 && isRefBlock(alts.get(0))) {
            stats.refBlocks++;
            return;
        }
        String id = vc.hasID() ? vc.getID() : null;
        String filter = vc.isFiltered() ? String.join(";", vc.getFilters()) : (vc.filtersWereApplied() ? "PASS" : null);
        Double qual = vc.hasLog10PError() ? vc.getPhredScaledQual() : null;
        Genotype g = sample == null ? null : vc.getGenotype(sample);
        String ref = vc.getReference().getBaseString();
        for (int i = 0; i < alts.size(); i++) {
            Allele a = alts.get(i);
            if (isRefBlock(a)) continue; // <NON_REF> ao lado de um ALT real
            if (a.isSymbolic() || a.isNoCall() || a.getDisplayString().equals("*")) {
                stats.skippedSymbolic++;
                continue;
            }
            VariantKey k;
            try {
                k = normalizer.normalize(build, contig, vc.getStart(), ref, a.getBaseString());
            } catch (RuntimeException e) {
                stats.failedNormalization++;
                stats.message(vc.getContig() + ":" + vc.getStart() + " " + e.getMessage());
                continue;
            }
            stats.rows++;
            List<massa.store.SampleCall> calls = new java.util.ArrayList<>();
            for (String s : pedSamples) {
                Genotype pg = vc.getGenotype(s);
                calls.add(new massa.store.SampleCall(s, genotype(vc, pg, i + 1),
                        pg != null && pg.hasDP() ? pg.getDP() : null, pg != null && pg.hasGQ() ? pg.getGQ() : null));
            }
            out.add(new VariantRow(k, id, filter, qual, genotype(vc, g, i + 1), calls));
        }
    }

    private static boolean isRefBlock(Allele a) {
        String s = a.getDisplayString();
        return s.equals("<NON_REF>") || s.equals("<*>");
    }

    /** GT reescrito para o ALT de indice altIndex (1-based): 0 fica 0, o ALT vira 1, o resto vira '.'. */
    static String genotype(VariantContext vc, Genotype g, int altIndex) {
        if (g == null || g.getPloidy() == 0) return null;
        StringBuilder sb = new StringBuilder();
        String sep = g.isPhased() ? "|" : "/";
        for (Allele a : g.getAlleles()) {
            if (!sb.isEmpty()) sb.append(sep);
            if (a.isNoCall()) sb.append('.');
            else if (a.isReference()) sb.append('0');
            else sb.append(vc.getAlleleIndex(a) == altIndex ? "1" : ".");
        }
        return sb.toString();
    }

    @Override
    public void close() {
        reader.close();
    }
}
