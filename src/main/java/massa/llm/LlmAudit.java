package massa.llm;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.function.Function;
import massa.store.MassaStore;

/**
 * Registro de toda chamada a modelo de linguagem na tabela {@code llm_audit}, inclusive as rejeitadas pelos
 * validadores e as que falharam (ADR-11). A chave de API nunca passa por aqui.
 */
public final class LlmAudit {
    /** Uma linha de auditoria. {@code promptText} e {@code null} quando o texto de entrada nao pode ser gravado. */
    public record Entry(String agent, String runIdOrNull, String vkeyOrNull, String modelId, boolean isLocal,
                        String promptSha256, int promptChars, String promptText, String responseText,
                        int inputTokens, int outputTokens, long millis, boolean accepted, String rejectReason) {}

    /** Quem chama e se o texto do pedido pode ser gravado (a curadoria de fenotipo grava so o hash). */
    public record Context(String agent, String runIdOrNull, String vkeyOrNull, boolean storePrompt) {}

    /** Resultado de uma chamada auditada: o texto so e devolvido quando o validador aceitou. */
    public record Outcome(boolean accepted, String text, String rejectReason) {}

    private final MassaStore store;

    public LlmAudit(MassaStore store) {
        this.store = store;
    }

    public synchronized void record(Entry e) throws SQLException {
        try (var ps = store.connection().prepareStatement(
                "INSERT INTO llm_audit VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setTimestamp(1, Timestamp.from(Instant.now()));
            ps.setString(2, e.agent());
            ps.setString(3, e.runIdOrNull());
            ps.setString(4, e.vkeyOrNull());
            ps.setString(5, e.modelId());
            ps.setBoolean(6, e.isLocal());
            ps.setString(7, e.promptSha256());
            ps.setInt(8, e.promptChars());
            ps.setString(9, e.promptText());
            ps.setString(10, e.responseText());
            ps.setInt(11, e.inputTokens());
            ps.setInt(12, e.outputTokens());
            ps.setLong(13, e.millis());
            ps.setBoolean(14, e.accepted());
            ps.setString(15, e.rejectReason());
            ps.executeUpdate();
        }
    }

    /**
     * Chama o modelo, valida a resposta e grava a auditoria em todos os casos. O validador devolve o motivo da
     * rejeicao, ou vazio para aceitar. Uma falha de rede e gravada como rejeicao e relancada.
     */
    public Outcome complete(LlmClient client, Context ctx, LlmRequest req, Function<String, Optional<String>> validator)
            throws IOException, SQLException {
        String full = req.fullText();
        String sha = sha256(full);
        String prompt = ctx.storePrompt() ? full : null;
        LlmResponse resp;
        try {
            resp = client.complete(req);
        } catch (IOException | RuntimeException e) {
            record(new Entry(ctx.agent(), ctx.runIdOrNull(), ctx.vkeyOrNull(), client.modelId(), client.isLocal(),
                    sha, full.length(), prompt, null, 0, 0, 0, false, "falha na chamada: " + e.getMessage()));
            throw e;
        }
        Optional<String> reject;
        try {
            reject = validator.apply(resp.text());
        } catch (RuntimeException e) {
            reject = Optional.of("validador falhou: " + e.getMessage());
        }
        record(new Entry(ctx.agent(), ctx.runIdOrNull(), ctx.vkeyOrNull(), client.modelId(), client.isLocal(),
                sha, full.length(), prompt, resp.text(), resp.inputTokens(), resp.outputTokens(), resp.millis(),
                reject.isEmpty(), reject.orElse(null)));
        return new Outcome(reject.isEmpty(), reject.isEmpty() ? resp.text() : null, reject.orElse(null));
    }

    public static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponivel", e);
        }
    }
}
