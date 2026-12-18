package massa.prioritize.acmg;

import java.util.ArrayList;
import java.util.List;
import massa.core.VariantKey;
import massa.prioritize.VariantView;

/**
 * Criterios que dependem de contexto e nunca pontuam sozinhos: PM5 (outra troca P/LP no mesmo
 * nucleotideo), PM4 e BP7 por consequencia; PS1 fica sempre nao avaliado (exige comparar o
 * aminoacido resultante, que o MASSA nao calcula).
 */
public final class ClinvarContextRules implements EvidenceRule {
    private final ClinvarLookup clinvar;
    private final int minStars;

    public ClinvarContextRules(ClinvarLookup clinvar, int minStars) {
        this.clinvar = clinvar;
        this.minStars = minStars;
    }

    private static boolean has(VariantView v, String term) {
        return v.present("vep.consequence") && v.get("vep.consequence").value().contains(term);
    }

    @Override
    public List<Evidence> evaluate(VariantView v, List<Evidence> soFar) {
        List<Evidence> out = new ArrayList<>();
        out.add(Evidence.notEvaluated("PS1", true, Strength.STRONG, "comparar aminoacido com variante P/LP conhecida requer curadoria"));
        if (has(v, "missense_variant") && v.present("vep.protein_pos") && v.present("vep.amino_acids")
                && v.ref().length() == 1 && v.alt().length() == 1) {
            VariantKey k = VariantKey.parse(v.vkey());
            for (ClinvarLookup.Neighbor n : clinvar.snvsAt(k)) {
                if (n.alt().equals(v.alt()) || !n.pathogenic() || n.stars() < minStars) continue;
                out.add(Evidence.suggested("PM5", true, Strength.MODERATE, "ClinVar tem " + n.ref() + ">" + n.alt()
                        + " na mesma posicao como " + n.clnsig() + " (" + n.stars() + " estrelas); conferir se o aminoacido"
                        + " difere (PM5) ou e o mesmo (PS1), codon " + v.get("vep.protein_pos").value()));
                break;
            }
        }
        if (has(v, "inframe_insertion") || has(v, "inframe_deletion") || has(v, "stop_lost")) {
            out.add(Evidence.suggested("PM4", true, Strength.MODERATE, "altera o comprimento da proteina; fora de regiao repetitiva?"));
        }
        if (has(v, "synonymous_variant") && !has(v, "splice_region_variant")) {
            out.add(Evidence.suggested("BP7", false, Strength.SUPPORTING, "sinonima fora de regiao de splice; conferir conservacao"));
        }
        return out;
    }
}
