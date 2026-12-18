package massa.llm;

import java.sql.SQLException;
import massa.llm.agent.LiteratureAgent;
import massa.store.MassaStore;

/** Gravacao dos resultados dos agentes; fica fora do pacote dos agentes, que nao tocam no banco. */
public final class LlmTables {
    public static final String DRAFT = "RASCUNHO";

    private LlmTables() {}

    /** Substitui as afirmacoes de literatura da variante; todas entram como rascunho. */
    public static void saveLiterature(MassaStore store, String runId, String vkey, LiteratureAgent.Result r) throws SQLException {
        var conn = store.connection();
        synchronized (store) {
            try (var del = conn.prepareStatement("DELETE FROM llm_literature WHERE run_id = ? AND vkey = ?")) {
                del.setString(1, runId);
                del.setString(2, vkey);
                del.executeUpdate();
            }
            try (var ps = conn.prepareStatement("INSERT INTO llm_literature VALUES (?, ?, ?, ?, ?, ?)")) {
                for (LiteratureAgent.Claim c : r.claims()) {
                    ps.setString(1, runId);
                    ps.setString(2, vkey);
                    ps.setString(3, c.text());
                    ps.setString(4, String.join(",", c.pmids()));
                    ps.setBoolean(5, c.verified());
                    ps.setString(6, DRAFT);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        }
    }
}
