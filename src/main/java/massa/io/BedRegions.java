package massa.io;

import htsjdk.samtools.util.Interval;
import htsjdk.samtools.util.OverlapDetector;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import massa.core.Contigs;
import massa.core.VariantKey;

/** Regioes de um BED (0-based, fim aberto) guardadas como intervalos 1-based fechados. */
public final class BedRegions {
    private final OverlapDetector<Interval> detector = new OverlapDetector<>(0, 0);
    private final Set<String> names = new LinkedHashSet<>();
    private long totalBases;

    private BedRegions() {}

    public static BedRegions read(Path p) throws IOException {
        BedRegions r = new BedRegions();
        try (BufferedReader in = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
            String line;
            int n = 0;
            while ((line = in.readLine()) != null) {
                n++;
                String t = line.strip();
                if (t.isEmpty() || t.startsWith("#") || t.startsWith("track") || t.startsWith("browser")) continue;
                String[] f = line.split("\t", -1);
                if (f.length < 3) throw new IllegalArgumentException(p.getFileName() + ", linha " + n + ": esperadas 3 colunas separadas por tabulacao");
                long start;
                long end;
                try {
                    start = Long.parseLong(f[1].trim());
                    end = Long.parseLong(f[2].trim());
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(p.getFileName() + ", linha " + n + ": inicio e fim devem ser inteiros");
                }
                if (start < 0 || start >= end || end > Integer.MAX_VALUE) {
                    throw new IllegalArgumentException(p.getFileName() + ", linha " + n + ": exige 0 <= inicio < fim");
                }
                String contig;
                try {
                    contig = Contigs.normalize(f[0]);
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException(p.getFileName() + ", linha " + n + ": " + e.getMessage());
                }
                String name = f.length > 3 && !f[3].isBlank() ? f[3].trim() : null;
                Interval iv = new Interval(contig, (int) start + 1, (int) end, false, name);
                r.detector.addLhs(iv, iv);
                if (name != null) r.names.add(name);
                r.totalBases += end - start;
            }
        }
        return r;
    }

    private Collection<Interval> hits(VariantKey k) {
        int end = k.pos() + k.ref().length() - 1;
        return detector.getOverlaps(new Interval(k.contig(), k.pos(), end));
    }

    public boolean overlaps(VariantKey k) {
        return !hits(k).isEmpty();
    }

    /** Nomes das regioes que a variante sobrepoe (vazio se nenhuma tiver nome). */
    public List<String> names(VariantKey k) {
        List<String> out = new ArrayList<>();
        for (Interval i : hits(k)) if (i.getName() != null && !out.contains(i.getName())) out.add(i.getName());
        return out;
    }

    /** Soma dos comprimentos das linhas do BED (regioes sobrepostas contam duas vezes). */
    public long totalBases() { return totalBases; }

    public Set<String> regionNames() { return Set.copyOf(names); }
}
