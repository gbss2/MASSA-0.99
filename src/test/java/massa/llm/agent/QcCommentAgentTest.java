package massa.llm.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import massa.llm.FakeLlmClient;
import massa.llm.GuardedLlmClient;
import massa.llm.LlmAudit;
import massa.llm.PayloadGuard;
import massa.qc.QcFlags;
import massa.qc.VcfQc;
import massa.store.MassaStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QcCommentAgentTest {
    @TempDir Path dir;
    final VcfQc.Metrics m = new VcfQc.Metrics(20000, 18000, 2000, 0, 11000, 7000, 11000.0 / 7000, 12000, 6000, 2.0,
            0.05, 0.9, Map.of("1", 20000L), List.of(new VcfQc.MaleX("NA12878", 10, 1, 0.1)));
    final List<QcFlags.Flag> flags = List.of(new QcFlags.Flag("titv_low", "Ti/Tv abaixo do esperado para wes", 11000.0 / 7000, 2.5));

    GuardedLlmClient client(FakeLlmClient f) {
        return new GuardedLlmClient(f, new PayloadGuard(g -> false, h -> false, List.of(), List.of()));
    }

    @Test void comentarioComNumeroInexistenteOuAlertaNaoEmitidoEDescartado() throws Exception {
        try (MassaStore s = MassaStore.open(dir.resolve("a.duckdb"))) {
            FakeLlmClient llm = new FakeLlmClient(true, "{\"comments\":["
                    + "{\"flag\":\"titv_low\",\"text\":\"Ti/Tv de 1,57 abaixo de 2.5; confira o alvo da captura.\"},"
                    + "{\"flag\":\"titv_low\",\"text\":\"Ti/Tv de 1,9 indica muitos falsos positivos.\"},"
                    + "{\"flag\":\"sex_mismatch\",\"text\":\"Confira o sexo.\"}]}");
            var r = new QcCommentAgent(client(llm), new LlmAudit(s), 256).comment("r1", m, flags);
            assertThat(r.accepted()).isTrue();
            assertThat(r.comments()).extracting(QcCommentAgent.Comment::text).containsExactly("Ti/Tv de 1,57 abaixo de 2.5; confira o alvo da captura.");
            assertThat(r.discarded()).isEqualTo(2);
            assertThat(llm.requests().get(0).user()).doesNotContain("NA12878");
        }
    }

    @Test void semAlertaNaoChamaOModeloEExternoEErro() throws Exception {
        try (MassaStore s = MassaStore.open(dir.resolve("b.duckdb"))) {
            FakeLlmClient llm = new FakeLlmClient(true);
            assertThat(new QcCommentAgent(client(llm), new LlmAudit(s), 256).comment("r1", m, List.of()).comments()).isEmpty();
            assertThat(llm.requests()).isEmpty();
            FakeLlmClient ext = new FakeLlmClient(false, "{}");
            assertThatThrownBy(() -> new QcCommentAgent(client(ext), new LlmAudit(s), 256).comment("r1", m, flags))
                    .hasMessage(QcCommentAgent.LOCAL_ONLY);
        }
    }

    @Test void numerosConhecidosAceitamArredondamentoEPercentual() {
        List<Double> known = List.of(0.05, 1.5714);
        assertThat(QcCommentAgent.numbersKnown("5% filtradas, Ti/Tv 1,57 e 1.571", known)).isTrue();
        assertThat(QcCommentAgent.numbersKnown("Ti/Tv 1,6", known)).isTrue();
        assertThat(QcCommentAgent.numbersKnown("Ti/Tv 1,8", known)).isFalse();
    }
}
