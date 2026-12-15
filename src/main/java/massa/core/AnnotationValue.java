package massa.core;

import java.util.Locale;
import java.util.Set;

/** Valor de anotacao com estado: distingue presente, ausente na base, nao consultado e erro (F-07). */
public record AnnotationValue(Status status, String value) {

    public enum Status { PRESENT, ABSENT, NOT_QUERIED, ERROR }

    private static final Set<String> PLACEHOLDERS = Set.of("null", "na", ".");

    public AnnotationValue {
        if (status == null) throw new IllegalArgumentException("status ausente");
        if (status == Status.PRESENT && value == null) throw new IllegalArgumentException("PRESENT exige valor");
    }

    public static AnnotationValue present(String v) {
        if (v == null || v.isEmpty()) throw new IllegalArgumentException("valor vazio nao e PRESENT");
        if (PLACEHOLDERS.contains(v.trim().toLowerCase(Locale.ROOT)))
            throw new IllegalArgumentException("marcador de ausencia nao e valor: " + v);
        return new AnnotationValue(Status.PRESENT, v);
    }

    public static AnnotationValue absent() { return new AnnotationValue(Status.ABSENT, null); }

    public static AnnotationValue notQueried() { return new AnnotationValue(Status.NOT_QUERIED, null); }

    public static AnnotationValue error(String message) { return new AnnotationValue(Status.ERROR, message); }

    /** PRESENT -> valor; ABSENT -> "."; NOT_QUERIED -> "NQ"; ERROR -> "ERR". */
    public String render() {
        switch (status) {
            case PRESENT: return value;
            case ABSENT: return ".";
            case NOT_QUERIED: return "NQ";
            default: return "ERR";
        }
    }
}
