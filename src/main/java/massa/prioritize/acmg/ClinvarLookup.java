package massa.prioritize.acmg;

import java.util.List;
import massa.core.VariantKey;

/** Consulta ao ClinVar local por posicao, para PM5 (outras trocas no mesmo nucleotideo). */
public interface ClinvarLookup {
    record Neighbor(String ref, String alt, String clnsig, int stars) {
        public boolean pathogenic() {
            return clnsig.contains("Pathogenic") || clnsig.contains("Likely_pathogenic");
        }
    }

    /** SNVs registradas no ClinVar na mesma posicao da chave (pode incluir a propria ALT). */
    List<Neighbor> snvsAt(VariantKey k);

    ClinvarLookup NONE = k -> List.of();
}
