package massa.prioritize.acmg;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import massa.io.out.StoredVariants;
import massa.prioritize.VariantView;
import massa.store.MassaStore;

/** Soma de pontos (Tavtigian 2020) e faixas de classe; BA1 aplicado domina. */
public final class PointsEngine {
    /** Criterios que o MASSA nunca avalia sozinho: entram como NOT_EVALUATED para toda variante. */
    public static final List<String> NEVER_AUTOMATIC = List.of("PS3", "BS3", "PS4", "PP1", "BS4", "PP2", "PP4",
            "BP1", "BP2", "BP5", "PM3", "BS2");
    private static final List<String> BENIGN_CODES = List.of("BS3", "BS4", "BP1", "BP2", "BP5", "BS2");

    private final List<EvidenceRule> rules;

    public PointsEngine(List<EvidenceRule> rules) { this.rules = List.copyOf(rules); }

    public static SuggestedClass classify(List<Evidence> evidence) {
        int pts = 0;
        boolean ba1 = false;
        for (Evidence e : evidence) {
            pts += e.points();
            if (e.code().equals("BA1") && e.state() == Evidence.State.APPLIED) ba1 = true;
        }
        if (ba1) return new SuggestedClass(pts, "Benign", true);
        String label;
        if (pts >= 10) label = "Pathogenic";
        else if (pts >= 6) label = "Likely pathogenic";
        else if (pts >= 0) label = "Uncertain significance";
        else if (pts >= -6) label = "Likely benign";
        else label = "Benign";
        return new SuggestedClass(pts, label, false);
    }

    /** Roda as regras e completa com os criterios nunca automaticos; um codigo aparece uma vez. */
    public List<Evidence> evaluate(VariantView v) {
        Map<String, Evidence> byCode = new TreeMap<>();
        List<Evidence> soFar = new ArrayList<>();
        for (EvidenceRule r : rules) {
            for (Evidence e : r.evaluate(v, List.copyOf(soFar))) {
                if (byCode.putIfAbsent(e.code(), e) == null) soFar.add(e);
            }
        }
        for (String code : NEVER_AUTOMATIC) {
            byCode.putIfAbsent(code, Evidence.notEvaluated(code, !BENIGN_CODES.contains(code), Strength.SUPPORTING,
                    "nao avaliado automaticamente"));
        }
        return new ArrayList<>(byCode.values());
    }

    /** Avalia as variantes aprovadas nos filtros (todas, se filter_result estiver vazio) e grava evidence e classification. */
    public long run(MassaStore store, String runId) throws Exception {
        java.util.Set<String> passed = passedKeys(store, runId);
        List<Object[]> ev = new ArrayList<>();
        List<Object[]> cls = new ArrayList<>();
        StoredVariants.forEach(store, runId, -1, s -> {
            if (passed != null && !passed.contains(s.vkey())) return;
            List<Evidence> list = evaluate(VariantView.of(s));
            for (Evidence e : list) {
                ev.add(new Object[] {runId, s.vkey(), e.code(), e.pathogenic(), e.strength().name(), e.state().name(),
                        e.points(), e.rationale(), String.join(",", e.sourceIds())});
            }
            SuggestedClass c = classify(list);
            cls.add(new Object[] {runId, s.vkey(), c.points(), c.label(), SuggestedClass.DISCLAIMER});
        });
        store.replaceRunRows("evidence", runId, ev);
        store.replaceRunRows("classification", runId, cls);
        return cls.size();
    }

    /** vkeys aprovadas, ou null se os filtros nao rodaram nesta execucao. */
    static java.util.Set<String> passedKeys(MassaStore store, String runId) throws java.sql.SQLException {
        java.util.Set<String> out = new java.util.HashSet<>();
        boolean any = false;
        try (var ps = store.connection().prepareStatement("SELECT vkey, passed FROM filter_result WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    any = true;
                    if (rs.getBoolean(2)) out.add(rs.getString(1));
                }
            }
        }
        return any ? out : null;
    }
}
