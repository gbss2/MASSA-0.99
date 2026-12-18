package massa.llm;

import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import massa.llm.agent.AcmgDraftAgent;
import massa.llm.agent.LiteratureAgent;
import massa.store.MassaStore;

/** Gravacao dos resultados dos agentes; fica fora do pacote dos agentes, que nao tocam no banco. */
public final class LlmTables {
    public static final String DRAFT = "RASCUNHO";
    public static final String REVIEWED = "REVISADO";
    public static final String REJECTED = "REJEITADO";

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

    /** Monta a entrada so de leitura do agente de rascunho ACMG; vazio se a variante nao tem classificacao. */
    public static Optional<AcmgDraftAgent.DraftInput> draftInput(MassaStore store, String runId, String vkey) throws SQLException {
        var conn = store.connection();
        String label;
        int points;
        try (var ps = conn.prepareStatement("SELECT label, points FROM classification WHERE run_id = ? AND vkey = ?")) {
            ps.setString(1, runId);
            ps.setString(2, vkey);
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                label = rs.getString(1);
                points = rs.getInt(2);
            }
        }
        String gene = null, consequence = null, hgvsc = null, hgvsp = null;
        try (var ps = conn.prepareStatement("SELECT field, value FROM annotation WHERE run_id = ? AND vkey = ? AND status = 'PRESENT'"
                + " AND field IN ('vep.gene', 'vep.most_severe', 'vep.hgvsc', 'vep.hgvsp')")) {
            ps.setString(1, runId);
            ps.setString(2, vkey);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    switch (rs.getString(1)) {
                        case "vep.gene" -> gene = rs.getString(2);
                        case "vep.most_severe" -> consequence = rs.getString(2);
                        case "vep.hgvsc" -> hgvsc = rs.getString(2);
                        default -> hgvsp = rs.getString(2);
                    }
                }
            }
        }
        List<AcmgDraftAgent.EvidenceIn> ev = new ArrayList<>();
        try (var ps = conn.prepareStatement("SELECT code, state, points, rationale, source_ids FROM evidence WHERE run_id = ? AND vkey = ? ORDER BY code")) {
            ps.setString(1, runId);
            ps.setString(2, vkey);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    String ids = rs.getString(5);
                    List<String> src = ids == null || ids.isBlank() ? List.of()
                            : Arrays.stream(ids.split(",")).map(String::trim).filter(x -> !x.isEmpty()).toList();
                    ev.add(new AcmgDraftAgent.EvidenceIn(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getString(4), src));
                }
            }
        }
        return Optional.of(new AcmgDraftAgent.DraftInput(runId, vkey, gene, consequence, hgvsc, hgvsp, label, points, List.copyOf(ev)));
    }

    /** Grava (ou substitui) o rascunho aceito pelos validadores, sempre como RASCUNHO e sem revisor. */
    public static void saveDraft(MassaStore store, String runId, String vkey, String json) throws SQLException {
        synchronized (store) {
            try (var ps = store.connection().prepareStatement("INSERT OR REPLACE INTO llm_draft VALUES (?, ?, ?, ?, NULL, NULL, NULL)")) {
                ps.setString(1, runId);
                ps.setString(2, vkey);
                ps.setString(3, json);
                ps.setString(4, DRAFT);
                ps.executeUpdate();
            }
        }
    }

    /** Registra a revisao humana; devolve {@code false} se nao ha rascunho. */
    public static boolean review(MassaStore store, String runId, String vkey, String reviewer, boolean approve, String editedTextOrNull)
            throws SQLException {
        if (reviewer == null || reviewer.isBlank() || reviewer.length() > 100) throw new IllegalArgumentException("reviewer obrigatorio (ate 100 caracteres)");
        if (editedTextOrNull != null && editedTextOrNull.length() > 10_000) throw new IllegalArgumentException("edited_text longo demais");
        synchronized (store) {
            try (var ps = store.connection().prepareStatement(
                    "UPDATE llm_draft SET status = ?, reviewer = ?, reviewed_at = ?, edited_text = ? WHERE run_id = ? AND vkey = ?")) {
                ps.setString(1, approve ? REVIEWED : REJECTED);
                ps.setString(2, reviewer.trim());
                ps.setTimestamp(3, Timestamp.from(Instant.now()));
                ps.setString(4, editedTextOrNull == null || editedTextOrNull.isBlank() ? null : editedTextOrNull);
                ps.setString(5, runId);
                ps.setString(6, vkey);
                return ps.executeUpdate() == 1;
            }
        }
    }
}
