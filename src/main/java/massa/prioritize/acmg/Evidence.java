package massa.prioritize.acmg;

import java.util.List;

/**
 * Uma evidencia ACMG/AMP. So APPLIED pontua; SUGGESTED e NOT_EVALUATED ficam registradas para a
 * curadoria.
 */
public record Evidence(String code, boolean pathogenic, Strength strength, State state, String rationale,
                       List<String> sourceIds) {
    public enum State { APPLIED, SUGGESTED, NOT_EVALUATED }

    public Evidence {
        sourceIds = List.copyOf(sourceIds);
    }

    public int points() {
        if (state != State.APPLIED) return 0;
        return pathogenic ? strength.points() : -strength.points();
    }

    public static Evidence applied(String code, boolean pathogenic, Strength s, String rationale, List<String> sources) {
        return new Evidence(code, pathogenic, s, State.APPLIED, rationale, sources);
    }

    public static Evidence suggested(String code, boolean pathogenic, Strength s, String rationale) {
        return new Evidence(code, pathogenic, s, State.SUGGESTED, rationale, List.of());
    }

    public static Evidence notEvaluated(String code, boolean pathogenic, Strength s, String rationale) {
        return new Evidence(code, pathogenic, s, State.NOT_EVALUATED, rationale, List.of());
    }
}
