package massa.prioritize;

import java.util.ArrayList;
import java.util.List;
import massa.core.AnnotationValue;
import massa.io.out.StoredVariants;
import massa.store.MassaStore;

/**
 * Filtros duros, na ordem quality, frequency, consequence; para no primeiro que falha. O resgate
 * pelo ClinVar (P/LP com estrelas suficientes) aprova mesmo com falha em frequency ou consequence.
 * Falha de fonte nunca reprova: a variante passa com a marca unfiltered:&lt;campo&gt;.
 */
public final class FilterChain {
    public record Result(boolean passed, String failedFilterOrNull) {}

    static final List<String> FREQ_FIELDS = List.of("gnomad.af_grpmax", "gnomad.af", "myvariant.gnomad_genome_af");

    private final FilterConfig cfg;

    public FilterChain(FilterConfig cfg) { this.cfg = cfg; }

    public Result evaluate(VariantView v) {
        if (cfg.quality()) {
            String f = v.filter() == null ? "." : v.filter();
            if (!cfg.passValues().contains(f)) return new Result(false, "quality");
            if (v.qual() != null && v.qual() < cfg.minQual()) return new Result(false, "quality");
        }
        List<String> unfiltered = new ArrayList<>();
        String failed = null;
        if (cfg.frequency()) {
            String r = frequency(v);
            if (r != null && r.startsWith("unfiltered:")) unfiltered.add(r);
            else if (r != null) failed = r;
        }
        if (failed == null && cfg.consequence()) {
            String r = consequence(v);
            if (r != null && r.startsWith("unfiltered:")) unfiltered.add(r);
            else if (r != null) failed = r;
        }
        if (failed != null) {
            if (cfg.clinvarRescue() && rescued(v)) return new Result(true, "rescued:" + failed);
            return new Result(false, failed);
        }
        return new Result(true, unfiltered.isEmpty() ? null : String.join(",", unfiltered));
    }

    /** null = passa; "frequency" = reprova; "unfiltered:<campo>" = passa sem avaliar. */
    private String frequency(VariantView v) {
        boolean anyAbsent = false;
        String broken = null;
        for (String f : FREQ_FIELDS) {
            AnnotationValue a = v.get(f);
            switch (a.status()) {
                case PRESENT -> {
                    Double af = v.number(f);
                    if (af == null) {
                        broken = broken == null ? f : broken;
                        continue;
                    }
                    return af <= cfg.maxAf() ? null : "frequency";
                }
                case ABSENT -> anyAbsent = true;
                case NOT_QUERIED, ERROR -> {
                    if (broken == null && v.sourceOf(f) != null) broken = f;
                }
            }
        }
        if (anyAbsent) return null; // ausente na base de frequencia = rara
        return "unfiltered:" + (broken != null ? broken : "frequency");
    }

    private String consequence(VariantView v) {
        AnnotationValue impact = v.get("vep.impact");
        AnnotationValue csq = v.get("vep.consequence");
        if (csq.status() == AnnotationValue.Status.PRESENT) {
            for (String k : cfg.alwaysKeep()) if (csq.value().contains(k)) return null;
        }
        if (impact.status() == AnnotationValue.Status.PRESENT) {
            return cfg.impacts().contains(impact.value()) ? null : "consequence";
        }
        if (impact.status() == AnnotationValue.Status.ABSENT) return "consequence"; // VEP respondeu, sem transcrito
        return "unfiltered:vep.impact";
    }

    private boolean rescued(VariantView v) {
        AnnotationValue sig = v.get("clinvar.clnsig");
        Double stars = v.number("clinvar.stars");
        if (sig.status() != AnnotationValue.Status.PRESENT || stars == null) return false;
        String s = sig.value();
        boolean plp = s.contains("Pathogenic") || s.contains("Likely_pathogenic");
        boolean conflicting = s.contains("Conflicting");
        return plp && !conflicting && stars >= cfg.minStars();
    }

    /** Avalia todas as variantes da execucao e grava filter_result (substitui o resultado anterior). */
    public long run(MassaStore store, String runId) throws Exception {
        List<Object[]> rows = new ArrayList<>();
        StoredVariants.forEach(store, runId, -1, s -> {
            Result r = evaluate(VariantView.of(s));
            rows.add(new Object[] {runId, s.vkey(), r.passed(), r.failedFilterOrNull()});
        });
        store.replaceRunRows("filter_result", runId, rows);
        return rows.stream().filter(r -> (Boolean) r[2]).count();
    }
}
