package massa.prioritize.inherit;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import massa.store.MassaStore;

/**
 * Modos de heranca compativeis no trio (R-16): de novo, recessivo homozigoto, heterozigoto composto
 * (duas variantes aprovadas no mesmo gene, uma de cada genitor) e ligado ao X em menino. Genotipo so
 * conta com DP >= minDp e GQ >= minGq; o resto fica sem chamada. O resultado e candidato, nunca prova.
 */
public final class InheritanceAnnotator {
    public enum Mode { DE_NOVO, HOM_RECESSIVE, COMP_HET, X_LINKED }

    /** detail: para COMP_HET, "candidate:<vkey da outra variante>". */
    public record Call(Mode mode, String detail) {}

    public record Gt(String gt, Integer dp, Integer gq) {}

    private final Pedigree.Trio trio;
    private final int minDp;
    private final int minGq;

    public InheritanceAnnotator(Pedigree.Trio trio, int minDp, int minGq) {
        this.trio = trio;
        this.minDp = minDp;
        this.minGq = minGq;
    }

    public InheritanceAnnotator(Pedigree.Trio trio) { this(trio, 10, 20); }

    /** Numero de alelos ALT, ou -1 se sem chamada confiavel. */
    int alts(Gt g) {
        if (g == null || g.gt() == null || g.dp() == null || g.gq() == null || g.dp() < minDp || g.gq() < minGq) return -1;
        int n = 0;
        for (String a : g.gt().split("[/|]")) {
            if (a.equals(".")) return -1;
            if (a.equals("1")) n++;
        }
        return n;
    }

    private static boolean onX(String vkey) {
        String c = vkey.split(":")[1];
        return c.equals("X");
    }

    /**
     * vkeys: variantes a considerar (as aprovadas nos filtros); genes: vkey -> gene (vep.gene).
     * Devolve vkey -> chamadas, so para variantes com algum modo.
     */
    public Map<String, List<Call>> annotate(Map<String, Map<String, Gt>> genotypes, Set<String> vkeys, Map<String, String> genes) {
        String c = trio.child().id();
        String f = trio.father().id();
        String m = trio.mother().id();
        boolean male = trio.child().sex() == Pedigree.Sex.MALE;
        Map<String, List<Call>> out = new TreeMap<>();
        Map<String, List<String>> fromFather = new HashMap<>();
        Map<String, List<String>> fromMother = new HashMap<>();
        for (String k : vkeys) {
            Map<String, Gt> g = genotypes.getOrDefault(k, Map.of());
            int ca = alts(g.get(c));
            int fa = alts(g.get(f));
            int ma = alts(g.get(m));
            if (ca < 0) continue;
            if (onX(k) && male) {
                if (ca >= 1 && ma == 1 && fa == 0) add(out, k, new Call(Mode.X_LINKED, "mae heterozigota, pai referencia"));
                continue;
            }
            if (ca == 1 && fa == 0 && ma == 0) add(out, k, new Call(Mode.DE_NOVO, "pais 0/0"));
            if (ca == 2 && fa == 1 && ma == 1) add(out, k, new Call(Mode.HOM_RECESSIVE, "pais heterozigotos"));
            String gene = genes.get(k);
            if (ca == 1 && gene != null) {
                if (fa == 1 && ma == 0) fromFather.computeIfAbsent(gene, x -> new ArrayList<>()).add(k);
                if (ma == 1 && fa == 0) fromMother.computeIfAbsent(gene, x -> new ArrayList<>()).add(k);
            }
        }
        for (Map.Entry<String, List<String>> e : fromFather.entrySet()) {
            List<String> mat = fromMother.getOrDefault(e.getKey(), List.of());
            if (mat.isEmpty()) continue;
            for (String p : e.getValue()) add(out, p, new Call(Mode.COMP_HET, "candidate:" + mat.get(0)));
            for (String q : mat) add(out, q, new Call(Mode.COMP_HET, "candidate:" + e.getValue().get(0)));
        }
        return out;
    }

    private static void add(Map<String, List<Call>> out, String k, Call c) {
        out.computeIfAbsent(k, x -> new ArrayList<>()).add(c);
    }

    /** Le da execucao os genotipos do trio e os genes (vep.gene) e anota as variantes dadas. */
    public Map<String, List<Call>> run(MassaStore store, String runId, Set<String> vkeys) throws SQLException {
        Map<String, Map<String, Gt>> gts = new LinkedHashMap<>();
        try (PreparedStatement ps = store.connection().prepareStatement(
                "SELECT vkey, sample, gt, dp, gq FROM genotype WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int dp = rs.getInt(4);
                    Integer dpv = rs.wasNull() ? null : dp;
                    int gq = rs.getInt(5);
                    Integer gqv = rs.wasNull() ? null : gq;
                    gts.computeIfAbsent(rs.getString(1), x -> new HashMap<>()).put(rs.getString(2), new Gt(rs.getString(3), dpv, gqv));
                }
            }
        }
        Map<String, String> genes = new HashMap<>();
        try (PreparedStatement ps = store.connection().prepareStatement(
                "SELECT vkey, value FROM annotation WHERE run_id = ? AND field = 'vep.gene' AND status = 'PRESENT'")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) genes.put(rs.getString(1), rs.getString(2));
            }
        }
        return annotate(gts, vkeys, genes);
    }
}
