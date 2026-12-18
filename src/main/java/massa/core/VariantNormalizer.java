package massa.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Normalizacao de variantes (Tan et al., 2015): aparar sufixo comum com alinhamento a esquerda
 * contra a referencia, depois aparar prefixo comum. Multialelicos sao divididos em uma chave por ALT.
 */
public final class VariantNormalizer {
    private final ReferenceGenome ref;

    /** @param refOrNull referencia; sem ela, casos que exigem ler a sequencia lancam NeedsReferenceException */
    public VariantNormalizer(ReferenceGenome refOrNull) {
        this.ref = refOrNull;
    }

    public VariantKey normalize(GenomeBuild b, String contig, int pos, String refAllele, String altAllele) {
        String r = refAllele.toUpperCase(Locale.ROOT);
        String a = altAllele.toUpperCase(Locale.ROOT);
        int p = pos;
        if (ref != null && !r.isEmpty()) {
            String actual = ref.bases(contig, p, p + r.length() - 1);
            if (!actual.equals(r))
                throw new IllegalArgumentException("REF nao confere com a referencia: " + contig + ":" + p
                        + " esperado " + actual + ", recebido " + r);
        }
        // A) aparar sufixo comum; ao esvaziar um alelo, recuar uma base e prefixa-la (alinhamento a esquerda)
        while (!r.isEmpty() && !a.isEmpty() && r.charAt(r.length() - 1) == a.charAt(a.length() - 1)) {
            r = r.substring(0, r.length() - 1);
            a = a.substring(0, a.length() - 1);
            if (r.isEmpty() || a.isEmpty()) {
                if (ref == null)
                    throw new NeedsReferenceException("normalizar " + contig + ":" + pos + ":" + refAllele + ":"
                            + altAllele + " exige a sequencia de referencia");
                if (p <= 1) throw new IllegalArgumentException("nao ha base anterior a posicao 1");
                p = p - 1;
                char base = ref.base(contig, p);
                r = base + r;
                a = base + a;
            }
        }
        // B) aparar prefixo comum mantendo ao menos uma base em cada alelo
        while (r.length() >= 2 && a.length() >= 2 && r.charAt(0) == a.charAt(0)) {
            r = r.substring(1);
            a = a.substring(1);
            p = p + 1;
        }
        return new VariantKey(b, contig, p, r, a);
    }

    /** Uma chave por ALT; ignora '*', '.', alelos simbolicos (&lt;...&gt;) e ALT igual a REF. */
    public List<VariantKey> split(GenomeBuild b, String contig, int pos, String refAllele, List<String> alts) {
        List<VariantKey> out = new ArrayList<>();
        for (String alt : alts) {
            if (alt == null) continue;
            String a = alt.trim();
            if (a.isEmpty() || a.equals("*") || a.equals(".") || (a.startsWith("<") && a.endsWith(">"))) continue;
            if (a.equalsIgnoreCase(refAllele)) continue;
            VariantKey k = normalize(b, contig, pos, refAllele, a);
            if (!out.contains(k)) out.add(k);
        }
        return out;
    }

    /** SPDI (0-based); insercao/delecao pura recebe a base ancora anterior antes de normalizar. */
    public VariantKey fromSpdi(GenomeBuild b, Spdi s) {
        String contig = Contigs.fromRefSeq(s.seqId(), b);
        if (s.deleted().isEmpty() || s.inserted().isEmpty()) {
            if (ref == null) throw new NeedsReferenceException(s);
            int p = s.position0(); // base anterior, em 1-based
            if (p < 1) throw new IllegalArgumentException("SPDI sem base anterior: " + s);
            char base = ref.base(contig, p);
            return normalize(b, contig, p, base + s.deleted(), base + s.inserted());
        }
        return normalize(b, contig, s.position0() + 1, s.deleted(), s.inserted());
    }
}
