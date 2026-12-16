package massa.bench;

import htsjdk.samtools.util.CloseableIterator;
import htsjdk.variant.variantcontext.Allele;
import htsjdk.variant.variantcontext.VariantContext;
import htsjdk.variant.vcf.VCFFileReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import massa.core.Contigs;
import massa.core.GenomeBuild;
import massa.core.NeedsReferenceException;
import massa.core.VariantKey;
import massa.core.VariantNormalizer;
import massa.store.VariantRow;

/**
 * Variantes de entrada para o benchmark, amostradas de um ClinVar instalado. A amostra e
 * reprodutivel: mesma semente, mesmo arquivo, mesmas variantes.
 */
public final class SyntheticVariants {
    private static final char[] BASES = {'A', 'C', 'G', 'T'};
    private static final int MAX_OFFSET = 1000;

    private SyntheticVariants() {}

    /** Resultado da amostragem: as variantes (ordenadas) e quantas foram completadas ao acaso. */
    public record Sample(List<VariantRow> rows, long recordsRead, int filled) {}

    /**
     * Le o VCF em streaming e amostra n registros por reservoir sampling com Random(seed). So
     * entram ALTs que normalizam sem FASTA (SNVs e indels ja alinhados). Se o arquivo tiver menos
     * que n, completa com SNVs aleatorios perto de registros amostrados, nos mesmos contigs, com
     * ALT diferente do REF do registro vizinho.
     */
    public static Sample fromClinvar(Path clinvarVcfGz, int n, long seed) {
        if (n < 1) throw new IllegalArgumentException("n deve ser >= 1");
        GenomeBuild build = GenomeBuild.GRCH38; // so a forma da chave importa aqui
        VariantNormalizer norm = new VariantNormalizer(null);
        Random rnd = new Random(seed);
        List<VariantKey> reservoir = new ArrayList<>(n);
        long seen = 0;
        long read = 0;
        try (VCFFileReader r = new VCFFileReader(clinvarVcfGz, false);
             CloseableIterator<VariantContext> it = r.iterator()) {
            while (it.hasNext()) {
                VariantContext vc = it.next();
                read++;
                VariantKey k = firstKey(vc, build, norm);
                if (k == null) continue;
                seen++;
                if (reservoir.size() < n) {
                    reservoir.add(k);
                } else {
                    long j = (long) (rnd.nextDouble() * seen);
                    if (j < n) reservoir.set((int) j, k);
                }
            }
        }
        if (reservoir.isEmpty()) {
            throw new IllegalArgumentException("nenhuma variante utilizavel em " + clinvarVcfGz);
        }
        Set<VariantKey> keys = new LinkedHashSet<>(reservoir);
        int filled = 0;
        List<VariantKey> neighbours = List.copyOf(reservoir);
        while (keys.size() < n) {
            VariantKey nb = neighbours.get(rnd.nextInt(neighbours.size()));
            char ref = nb.ref().charAt(0);
            char alt;
            do {
                alt = BASES[rnd.nextInt(BASES.length)];
            } while (alt == ref);
            int pos = nb.pos() + 1 + rnd.nextInt(MAX_OFFSET);
            if (keys.add(new VariantKey(build, nb.contig(), pos, String.valueOf(ref), String.valueOf(alt)))) filled++;
        }
        List<VariantKey> sorted = new ArrayList<>(keys);
        Collections.sort(sorted);
        List<VariantRow> rows = new ArrayList<>(sorted.size());
        for (VariantKey k : sorted) rows.add(new VariantRow(k, "bench", "PASS", null, "0/1"));
        return new Sample(List.copyOf(rows), read, filled);
    }

    /** Mesma amostra com o build pedido na chave. */
    public static List<VariantRow> withBuild(List<VariantRow> rows, GenomeBuild b) {
        List<VariantRow> out = new ArrayList<>(rows.size());
        for (VariantRow r : rows) {
            VariantKey k = r.key();
            out.add(new VariantRow(new VariantKey(b, k.contig(), k.pos(), k.ref(), k.alt()),
                    r.inputId(), r.filter(), r.qual(), r.genotype()));
        }
        return out;
    }

    private static VariantKey firstKey(VariantContext vc, GenomeBuild b, VariantNormalizer norm) {
        String contig;
        try {
            contig = Contigs.normalize(vc.getContig());
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (!Contigs.isPrimary(contig)) return null;
        for (Allele a : vc.getAlternateAlleles()) {
            if (a.isSymbolic() || a.isNoCall() || a.getDisplayString().equals("*")) continue;
            try {
                return norm.normalize(b, contig, vc.getStart(), vc.getReference().getBaseString(), a.getBaseString());
            } catch (NeedsReferenceException | IllegalArgumentException e) {
                return null; // indel que precisa da FASTA para alinhar: fica fora da amostra
            }
        }
        return null;
    }
}
