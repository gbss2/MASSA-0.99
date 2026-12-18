package massa.store;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import massa.core.VariantKey;

/** Cache persistente de anotacoes, chaveado por (fonte, versao, variante). */
public final class AnnotationCache {
    private static final int CHUNK = 500;
    private final MassaStore store;

    public AnnotationCache(MassaStore store) {
        this.store = store;
    }

    /** Devolve os payloads JSON ainda validos (fetched_at dentro do TTL). TTL zero nunca acerta. */
    public Map<VariantKey, String> getAll(String source, String version, List<VariantKey> keys, Duration ttl)
            throws SQLException {
        Map<VariantKey, String> out = new HashMap<>();
        if (keys.isEmpty() || ttl.isZero() || ttl.isNegative()) return out;
        Map<String, VariantKey> byText = new HashMap<>();
        for (VariantKey k : keys) byText.put(k.toString(), k);
        List<String> texts = List.copyOf(byText.keySet());
        Timestamp cutoff = Timestamp.from(Instant.now().minus(ttl));
        // mesma conexao das escritas: sem o lock, uma leitura no meio da transacao de putAll de outra fonte
        // falhava (visto em 18/12/2026 com vep e myvariant na mesma execucao)
        synchronized (store) {
        for (int i = 0; i < texts.size(); i += CHUNK) {
            List<String> part = texts.subList(i, Math.min(texts.size(), i + CHUNK));
            String in = String.join(",", java.util.Collections.nCopies(part.size(), "?"));
            try (PreparedStatement ps = store.connection().prepareStatement(
                    "SELECT vkey, payload_json FROM annotation_cache WHERE source_name = ? AND source_version = ?"
                            + " AND fetched_at > ? AND vkey IN (" + in + ")")) {
                ps.setString(1, source);
                ps.setString(2, version);
                ps.setTimestamp(3, cutoff);
                for (int j = 0; j < part.size(); j++) ps.setString(4 + j, part.get(j));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) out.put(byText.get(rs.getString(1)), rs.getString(2));
                }
            }
        }
        }
        return out;
    }

    public void putAll(String source, String version, Map<VariantKey, String> payloadJson) throws SQLException {
        if (payloadJson.isEmpty()) return;
        var conn = store.connection();
        synchronized (store) {
            boolean auto = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT OR REPLACE INTO annotation_cache (source_name, source_version, vkey, payload_json, fetched_at)"
                            + " VALUES (?, ?, ?, ?, ?)")) {
                Timestamp now = Timestamp.from(Instant.now());
                for (var e : payloadJson.entrySet()) {
                    ps.setString(1, source);
                    ps.setString(2, version);
                    ps.setString(3, e.getKey().toString());
                    ps.setString(4, e.getValue());
                    ps.setTimestamp(5, now);
                    ps.addBatch();
                }
                ps.executeBatch();
                conn.commit();
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(auto);
            }
        }
    }
}
