package massa.core;

import java.util.Locale;

/** Montagem do genoma de referencia. Nao ha liftover silencioso (ADR-04). */
public enum GenomeBuild {
    GRCH37("GRCh37", "hg19"),
    GRCH38("GRCh38", "hg38");

    private final String label;
    private final String ucscName;

    GenomeBuild(String label, String ucscName) {
        this.label = label;
        this.ucscName = ucscName;
    }

    public String label() { return label; }

    public String ucscName() { return ucscName; }

    /** Aceita grch37, hg19, b37, grch38, hg38 (sem diferenciar caixa) e sufixos de patch, ex. GRCh38.p14. */
    public static GenomeBuild parse(String s) {
        if (s == null) throw new IllegalArgumentException("build ausente");
        String v = s.trim().toLowerCase(Locale.ROOT);
        int dot = v.indexOf('.');
        if (dot > 0) v = v.substring(0, dot);
        switch (v) {
            case "grch37": case "hg19": case "b37": return GRCH37;
            case "grch38": case "hg38": return GRCH38;
            default: throw new IllegalArgumentException("build desconhecido: " + s);
        }
    }
}
