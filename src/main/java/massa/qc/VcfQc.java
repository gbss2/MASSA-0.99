package massa.qc;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import massa.prioritize.inherit.Pedigree;
import massa.store.MassaStore;

/** Metricas de qualidade de uma execucao, calculadas so por codigo a partir de variant e genotype. */
public final class VcfQc {
    /** Fracao de heterozigotos em X (fora das PAR) de um individuo masculino do PED. */
    public record MaleX(String sample, long calls, long het, Double hetFraction) {}

    /** Metricas; razoes sem denominador ficam {@code null}. */
    public record Metrics(long total, long snvs, long indels, long other, long transitions, long transversions, Double titv,
                          long het, long homAlt, Double hetHom, double filteredFraction, double rsFraction,
                          Map<String, Long> perChromosome, List<MaleX> maleX) {}

    private VcfQc() {}

    /** Regioes pseudoautossomicas de X por build (1-based, inclusivas). */
    static long[][] par(String build) {
        return "GRCh37".equals(build)
                ? new long[][] {{60_001, 2_699_520}, {154_931_044, 155_260_560}}
                : new long[][] {{10_001, 2_781_479}, {155_701_383, 156_030_895}};
    }

    public static Metrics compute(MassaStore store, String runId, Pedigree pedOrNull) throws SQLException {
        var conn = store.connection();
        String build = "GRCh38";
        try (var ps = conn.prepareStatement("SELECT genome_build FROM run WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) throw new IllegalArgumentException("execucao inexistente: " + runId);
                if (rs.getString(1) != null) build = rs.getString(1);
            }
        }
        long total = 0, snv = 0, indel = 0, other = 0, ti = 0, tv = 0, het = 0, hom = 0, filtered = 0, rs = 0;
        Map<String, Long> perChrom = new TreeMap<>();
        try (var ps = conn.prepareStatement("SELECT chrom, ref, alt, input_id, filter, genotype FROM variant WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (var r = ps.executeQuery()) {
                while (r.next()) {
                    total++;
                    perChrom.merge(r.getString(1), 1L, Long::sum);
                    String ref = r.getString(2), alt = r.getString(3);
                    if (ref.length() == 1 && alt.length() == 1) {
                        snv++;
                        if (transition(ref.charAt(0), alt.charAt(0))) ti++; else tv++;
                    } else if (ref.length() != alt.length()) {
                        indel++;
                    } else {
                        other++;
                    }
                    String id = r.getString(4);
                    if (id != null && id.startsWith("rs")) rs++;
                    String f = r.getString(5);
                    if (f != null && !f.equals("PASS") && !f.equals(".")) filtered++;
                    switch (zygosity(r.getString(6))) {
                        case HET -> het++;
                        case HOM_ALT -> hom++;
                        default -> { /* referencia ou sem chamada */ }
                    }
                }
            }
        }
        List<MaleX> males = new java.util.ArrayList<>();
        if (pedOrNull != null) {
            long[][] par = par(build);
            for (Pedigree.Person p : pedOrNull.people()) {
                if (p.sex() != Pedigree.Sex.MALE) continue;
                long calls = 0, h = 0;
                try (var ps = conn.prepareStatement("SELECT v.pos, g.gt FROM genotype g JOIN variant v ON v.run_id = g.run_id AND v.vkey = g.vkey"
                        + " WHERE g.run_id = ? AND g.sample = ? AND v.chrom IN ('X', 'chrX')")) {
                    ps.setString(1, runId);
                    ps.setString(2, p.id());
                    try (var r = ps.executeQuery()) {
                        while (r.next()) {
                            long pos = r.getLong(1);
                            if ((pos >= par[0][0] && pos <= par[0][1]) || (pos >= par[1][0] && pos <= par[1][1])) continue;
                            Zygosity z = zygosity(r.getString(2));
                            if (z == Zygosity.HET || z == Zygosity.HOM_ALT) {
                                calls++;
                                if (z == Zygosity.HET) h++;
                            }
                        }
                    }
                }
                males.add(new MaleX(p.id(), calls, h, calls == 0 ? null : (double) h / calls));
            }
        }
        return new Metrics(total, snv, indel, other, ti, tv, tv == 0 ? null : (double) ti / tv, het, hom,
                hom == 0 ? null : (double) het / hom, total == 0 ? 0 : (double) filtered / total, total == 0 ? 0 : (double) rs / total,
                new LinkedHashMap<>(perChrom), List.copyOf(males));
    }

    static boolean transition(char a, char b) {
        String p = "" + Character.toUpperCase(a) + Character.toUpperCase(b);
        return p.equals("AG") || p.equals("GA") || p.equals("CT") || p.equals("TC");
    }

    enum Zygosity { HET, HOM_ALT, OTHER }

    static Zygosity zygosity(String gt) {
        if (gt == null) return Zygosity.OTHER;
        String[] a = gt.split("[/|]");
        if (a.length != 2 || a[0].equals(".") || a[1].equals(".")) return Zygosity.OTHER;
        if (!a[0].equals(a[1])) return Zygosity.HET;
        return a[0].equals("0") ? Zygosity.OTHER : Zygosity.HOM_ALT;
    }
}
