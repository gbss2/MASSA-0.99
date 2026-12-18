package massa.prioritize;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import massa.io.out.StoredVariants;
import massa.store.MassaStore;

/** Ordena as variantes aprovadas nos filtros pelo score composto e grava a tabela ranking. */
public final class Ranker {
    private static final ObjectMapper JSON = new ObjectMapper();

    public record Ranked(String vkey, int rank, CompositeScore.Score score, Integer points) {}

    private final CompositeScore scorer;

    public Ranker(CompositeScore scorer) { this.scorer = scorer; }

    /** Score desc (sem score por ultimo), pontos ACMG desc, vkey asc. */
    static final Comparator<Ranked> ORDER = Comparator
            .comparing((Ranked r) -> r.score().score() == null ? Double.NEGATIVE_INFINITY : r.score().score(), Comparator.reverseOrder())
            .thenComparing(r -> r.points() == null ? Integer.MIN_VALUE : r.points(), Comparator.reverseOrder())
            .thenComparing(Ranked::vkey);

    /** Ordena uma lista ja pontuada e numera a partir de 1. */
    static List<Ranked> rank(List<Ranked> scored) {
        List<Ranked> s = new ArrayList<>(scored);
        s.sort(ORDER);
        List<Ranked> out = new ArrayList<>();
        for (int i = 0; i < s.size(); i++) out.add(new Ranked(s.get(i).vkey(), i + 1, s.get(i).score(), s.get(i).points()));
        return out;
    }

    /** phenotype: vkey -> score de fenotipo em [0,1]; vazio se nao houver HPO. */
    public List<Ranked> run(MassaStore store, String runId, Map<String, Double> phenotype) throws Exception {
        Set<String> passed = passedKeys(store, runId);
        Map<String, Integer> points = points(store, runId);
        List<Ranked> scored = new ArrayList<>();
        StoredVariants.forEach(store, runId, -1, s -> {
            if (passed != null && !passed.contains(s.vkey())) return;
            Integer pts = points.get(s.vkey());
            scored.add(new Ranked(s.vkey(), 0, scorer.compute(VariantView.of(s), pts, phenotype.get(s.vkey())), pts));
        });
        List<Ranked> ranked = rank(scored);
        List<Object[]> rows = new ArrayList<>();
        for (Ranked r : ranked) {
            rows.add(new Object[] {runId, r.vkey(), r.rank(), r.score().score(), json(r.score().components()), json(r.score().missing())});
        }
        store.replaceRunRows("ranking", runId, rows);
        return ranked;
    }

    private static String json(Object o) {
        try {
            return JSON.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("falha ao serializar componentes", e);
        }
    }

    /** "rank 3; score 0.81 = acmg 0.24 + impact 0.20 + ... (phenotype ausente)". */
    public static String explain(Ranked r) {
        CompositeScore.Score s = r.score();
        if (s.score() == null) return "rank " + r.rank() + "; sem score (todos os componentes ausentes)";
        StringBuilder b = new StringBuilder(String.format(Locale.ROOT, "rank %d; score %.2f =", r.rank(), s.score()));
        for (int i = 0; i < s.components().size(); i++) {
            CompositeScore.Component c = s.components().get(i);
            b.append(i == 0 ? " " : " + ").append(String.format(Locale.ROOT, "%s %.2f", c.name(), c.contribution()));
        }
        if (!s.missing().isEmpty()) b.append(" (").append(String.join(", ", s.missing())).append(" ausente)");
        return b.toString();
    }

    private static Set<String> passedKeys(MassaStore store, String runId) throws SQLException {
        Set<String> out = new HashSet<>();
        boolean any = false;
        try (PreparedStatement ps = store.connection().prepareStatement("SELECT vkey, passed FROM filter_result WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    any = true;
                    if (rs.getBoolean(2)) out.add(rs.getString(1));
                }
            }
        }
        return any ? out : null;
    }

    private static Map<String, Integer> points(MassaStore store, String runId) throws SQLException {
        Map<String, Integer> out = new HashMap<>();
        try (PreparedStatement ps = store.connection().prepareStatement("SELECT vkey, points FROM classification WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int p = rs.getInt(2);
                    out.put(rs.getString(1), rs.wasNull() ? null : p);
                }
            }
        }
        return out;
    }
}
