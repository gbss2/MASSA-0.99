package massa.enrich;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import massa.store.MassaStore;

/** Lista de genes de uma execucao (vep.gene das aprovadas nos filtros) e gravacao da tabela enrichment. */
public final class Enrichment {
    private Enrichment() {}

    /** Genes (vep.gene) das variantes aprovadas; todas, se os filtros nao rodaram. */
    public static Set<String> genesOfRun(MassaStore store, String runId) throws SQLException {
        boolean filtered;
        try (PreparedStatement ps = store.connection().prepareStatement("SELECT count(*) FROM filter_result WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                filtered = rs.getLong(1) > 0;
            }
        }
        String sql = "SELECT DISTINCT a.value FROM annotation a"
                + (filtered ? " JOIN filter_result f ON f.run_id = a.run_id AND f.vkey = a.vkey AND f.passed" : "")
                + " WHERE a.run_id = ? AND a.field = 'vep.gene' AND a.status = 'PRESENT'";
        Set<String> out = new TreeSet<>();
        try (PreparedStatement ps = store.connection().prepareStatement(sql)) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(rs.getString(1).toUpperCase(java.util.Locale.ROOT));
            }
        }
        return out;
    }

    public static void save(MassaStore store, String runId, List<EnrichmentResult> results) throws SQLException {
        List<Object[]> rows = new ArrayList<>();
        for (EnrichmentResult r : results) {
            rows.add(new Object[] {runId, r.collection(), r.termId(), r.description(), r.k(), r.bigK(), r.n(), r.bigN(),
                    r.ratio(), r.p(), r.q(), String.join(",", r.genes())});
        }
        store.replaceRunRows("enrichment", runId, rows);
    }
}
