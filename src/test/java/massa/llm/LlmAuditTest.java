package massa.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import massa.config.MassaConfig;
import massa.store.MassaStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LlmAuditTest {
    @TempDir Path dir;

    @Test void gravaChamadaAceitaERejeitadaSemGuardarTextoQuandoProibido() throws Exception {
        try (MassaStore store = MassaStore.open(dir.resolve("a.duckdb"))) {
            LlmAudit audit = new LlmAudit(store);
            FakeLlmClient llm = new FakeLlmClient(true, "{\"ok\":true}", "lixo");
            LlmRequest req = new LlmRequest("sistema", "usuario", null, 100);
            var ok = audit.complete(llm, new LlmAudit.Context("teste", "r1", "GRCh38:1:3:G:A", true), req, t -> Optional.empty());
            var no = audit.complete(llm, new LlmAudit.Context("teste", "r1", null, false), req,
                    t -> t.startsWith("{") ? Optional.empty() : Optional.of("JSON invalido"));
            assertThat(ok.accepted()).isTrue();
            assertThat(ok.text()).isEqualTo("{\"ok\":true}");
            assertThat(no.accepted()).isFalse();
            assertThat(no.text()).isNull();
            try (var rs = store.connection().createStatement().executeQuery(
                    "SELECT accepted, reject_reason, prompt_text, prompt_sha256, prompt_chars, model_id, is_local, vkey"
                            + " FROM llm_audit ORDER BY accepted DESC")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getBoolean(1)).isTrue();
                assertThat(rs.getString(3)).contains("usuario");
                assertThat(rs.getString(4)).isEqualTo(LlmAudit.sha256(req.fullText())).hasSize(64);
                assertThat(rs.getString(6)).isEqualTo("fake-local");
                assertThat(rs.getBoolean(7)).isTrue();
                assertThat(rs.getString(8)).isEqualTo("GRCh38:1:3:G:A");
                assertThat(rs.next()).isTrue();
                assertThat(rs.getBoolean(1)).isFalse();
                assertThat(rs.getString(2)).isEqualTo("JSON invalido");
                assertThat(rs.getString(3)).isNull();
                assertThat(rs.getInt(5)).isEqualTo(req.fullText().length());
                assertThat(rs.next()).isFalse();
            }
            // falha de rede tambem e auditada
            assertThatThrownBy(() -> audit.complete(llm, new LlmAudit.Context("teste", "r1", null, true), req, t -> Optional.empty()))
                    .isInstanceOf(java.io.IOException.class);
            try (var rs = store.connection().createStatement().executeQuery("SELECT count(*) FROM llm_audit WHERE NOT accepted")) {
                rs.next();
                assertThat(rs.getInt(1)).isEqualTo(2);
            }
        }
    }

    @Test void configuracaoPadraoDeixaAgentesDesligados() throws Exception {
        LlmConfig cfg = LlmConfig.from(MassaConfig.load(null));
        assertThat(cfg.enabled()).isFalse();
        assertThat(cfg.baseUrl().getHost()).isEqualTo("127.0.0.1");
        assertThatThrownBy(cfg::requireEnabled).isInstanceOf(LlmConfig.DisabledException.class)
                .hasMessage("Agentes de IA desligados (llm.enabled=false)");
        assertThatThrownBy(() -> cfg.client(Map.<String, String>of()::get)).isInstanceOf(LlmConfig.DisabledException.class);
    }

    @Test void codigoDeSaidaDoAgenteDesligadoE2() {
        var cl = massa.cli.Main.commandLine();
        cl.getCommandSpec().addSubcommand("agente-teste", new picocli.CommandLine(new AgenteTeste()));
        assertThat(cl.execute("agente-teste")).isEqualTo(2);
    }

    @picocli.CommandLine.Command(name = "agente-teste")
    static final class AgenteTeste implements Runnable {
        @Override public void run() {
            try {
                LlmConfig.from(MassaConfig.load(null)).requireEnabled();
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
    }
}
