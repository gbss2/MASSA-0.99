package massa.prioritize.acmg;

import java.util.List;
import massa.prioritize.VariantView;

/** Regra que avalia um ou mais criterios para uma variante. */
public interface EvidenceRule {
    /**
     * soFar: evidencias ja produzidas pelas regras anteriores para a mesma variante (ex.: PP3 olha
     * se PVS1 foi aplicado).
     */
    List<Evidence> evaluate(VariantView v, List<Evidence> soFar);
}
