package massa.prioritize.inherit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import massa.prioritize.VariantView;
import massa.prioritize.acmg.Evidence;
import massa.prioritize.acmg.EvidenceRule;
import massa.prioritize.acmg.Strength;

/** PS2 (de novo) e PM3 (recessivo) so como sugestao: confirmar paternidade e fase e trabalho humano. */
public final class InheritanceRules implements EvidenceRule {
    private final Map<String, List<InheritanceAnnotator.Call>> calls;

    public InheritanceRules(Map<String, List<InheritanceAnnotator.Call>> calls) { this.calls = Map.copyOf(calls); }

    @Override
    public List<Evidence> evaluate(VariantView v, List<Evidence> soFar) {
        List<Evidence> out = new ArrayList<>();
        for (InheritanceAnnotator.Call c : calls.getOrDefault(v.vkey(), List.of())) {
            switch (c.mode()) {
                case DE_NOVO -> out.add(Evidence.suggested("PS2", true, Strength.STRONG,
                        "de novo no trio (" + c.detail() + "); confirmar paternidade e maternidade"));
                case HOM_RECESSIVE, COMP_HET -> out.add(Evidence.suggested("PM3", true, Strength.MODERATE,
                        c.mode().name().toLowerCase(java.util.Locale.ROOT) + " (" + c.detail() + "); confirmar fase e a outra variante"));
                case X_LINKED -> { /* modo informativo, sem criterio ACMG proprio */ }
            }
        }
        return out;
    }
}
