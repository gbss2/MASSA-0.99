package massa.core;

import java.util.Comparator;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Chave canonica de variante (ADR-03): build:contig:pos:ref:alt, pos 1-based,
 * contig sem "chr", alelos [ACGTN]+ em maiusculas. A normalizacao fica em VariantNormalizer.
 */
public record VariantKey(GenomeBuild build, String contig, int pos, String ref, String alt)
        implements Comparable<VariantKey> {

    private static final Pattern ALLELE = Pattern.compile("[ACGTN]+");

    private static final Comparator<VariantKey> ORDER = Comparator
            .comparing(VariantKey::build)
            .thenComparingInt((VariantKey k) -> contigRank(k.contig()))
            .thenComparing(VariantKey::contig)
            .thenComparingInt(VariantKey::pos)
            .thenComparing(VariantKey::ref)
            .thenComparing(VariantKey::alt);

    public VariantKey {
        if (build == null) throw new IllegalArgumentException("build ausente");
        if (ref == null || alt == null) throw new IllegalArgumentException("alelo ausente");
        contig = Contigs.normalize(contig);
        ref = ref.toUpperCase(Locale.ROOT);
        alt = alt.toUpperCase(Locale.ROOT);
        if (pos < 1) throw new IllegalArgumentException("pos deve ser >= 1: " + pos);
        if (!ALLELE.matcher(ref).matches() || !ALLELE.matcher(alt).matches())
            throw new IllegalArgumentException("alelo invalido: " + ref + ">" + alt);
        if (ref.equals(alt)) throw new IllegalArgumentException("ref igual a alt");
    }

    @Override
    public String toString() {
        return build.label() + ":" + contig + ":" + pos + ":" + ref + ":" + alt;
    }

    public static VariantKey parse(String s) {
        String[] p = s.split(":");
        if (p.length != 5) throw new IllegalArgumentException("chave invalida: " + s);
        return new VariantKey(GenomeBuild.parse(p[0]), p[1], Integer.parseInt(p[2]), p[3], p[4]);
    }

    @Override
    public int compareTo(VariantKey o) {
        return ORDER.compare(this, o);
    }

    /** 1..22 -> 1..22, X -> 23, Y -> 24, MT -> 25, demais -> 26 (desempate pelo nome). */
    static int contigRank(String c) {
        switch (c) {
            case "X": return 23;
            case "Y": return 24;
            case "MT": return 25;
            default:
                if (c.matches("[1-9][0-9]?")) {
                    int n = Integer.parseInt(c);
                    if (n <= 22) return n;
                }
                return 26;
        }
    }
}
