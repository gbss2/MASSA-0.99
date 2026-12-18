package massa.llm.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import massa.llm.FakeLlmClient;
import massa.llm.GuardedLlmClient;
import massa.llm.LlmAudit;
import massa.llm.LlmTables;
import massa.llm.PayloadGuard;
import massa.store.MassaStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AcmgDraftAgentTest {
    @TempDir Path dir;
    static final String VKEY = "GRCh38:17:43045712:G:A";
    final AcmgDraftAgent.DraftInput input = new AcmgDraftAgent.DraftInput("r1", VKEY, "BRCA1", "missense_variant",
            "NM_007294.4:c.5096G>A", "NP_009225.1:p.Arg1699Gln", "Uncertain significance", 3, List.of(
            new AcmgDraftAgent.EvidenceIn("PM2_Supporting", "APPLIED", 1, "ausente no gnomAD", List.of("gnomad:4.1")),
            new AcmgDraftAgent.EvidenceIn("PP3_Moderate", "APPLIED", 2, "REVEL 0,80", List.of("revel:1.3")),
            new AcmgDraftAgent.EvidenceIn("PS1", "SUGGESTED", 0, "mesma troca de aminoacido", List.of("clinvar:2024-12")),
            new AcmgDraftAgent.EvidenceIn("BA1", "NOT_EVALUATED", 0, "sem frequencia", List.of())));

    AcmgDraftAgent.Result run(MassaStore store, boolean local, String answer) throws Exception {
        FakeLlmClient llm = new FakeLlmClient(local, answer);
        PayloadGuard guard = new PayloadGuard(s -> s.equals("BRCA1"), h -> false, List.of("NA12878"), List.of());
        return new AcmgDraftAgent(new GuardedLlmClient(llm, guard), new LlmAudit(store), 512).draft(input);
    }

    static String answer(String summary, String code, String source) {
        return "{\"summary\":\"" + summary + "\",\"criteria\":[{\"code\":\"" + code + "\",\"justification\":\"curta\","
                + "\"source_ids\":[\"" + source + "\"]}]}";
    }

    @Test void codigoInexistenteOuNaoAvaliadoERejeitado() throws Exception {
        try (MassaStore store = MassaStore.open(dir.resolve("a.duckdb"))) {
            assertThat(run(store, true, answer("Resumo.", "PVS1", "gnomad:4.1")).rejectReason()).contains("PVS1");
            assertThat(run(store, true, answer("Resumo.", "BA1", "gnomad:4.1")).accepted()).isFalse();
            try (var rs = store.connection().createStatement().executeQuery("SELECT count(*) FROM llm_audit WHERE NOT accepted")) {
                rs.next();
                assertThat(rs.getInt(1)).isEqualTo(2);
            }
        }
    }

    @Test void sourceIdInventadoERejeitado() throws Exception {
        try (MassaStore store = MassaStore.open(dir.resolve("b.duckdb"))) {
            var r = run(store, true, answer("Resumo.", "PP3_Moderate", "gnomad:4.1"));
            assertThat(r.accepted()).isFalse();
            assertThat(r.rejectReason()).contains("source_id");
        }
    }

    @Test void classeDiferenteNoResumoERejeitada() throws Exception {
        try (MassaStore store = MassaStore.open(dir.resolve("c.duckdb"))) {
            assertThat(run(store, true, answer("A variante e provavelmente patogênica.", "PM2_Supporting", "gnomad:4.1"))
                    .rejectReason()).contains("Likely pathogenic");
            assertThat(run(store, true, answer("Variant is Likely benign.", "PM2_Supporting", "gnomad:4.1")).accepted()).isFalse();
            // o rotulo informado pode aparecer
            assertThat(run(store, true, answer("Significado incerto (Uncertain significance).", "PM2_Supporting", "gnomad:4.1"))
                    .accepted()).isTrue();
        }
    }

    @Test void respostaValidaEGravadaComoRascunhoESoRevisadoEExportado() throws Exception {
        try (MassaStore store = MassaStore.open(dir.resolve("d.duckdb"))) {
            var r = run(store, false, answer("Rascunho para revisao.", "PS1", "clinvar:2024-12"));
            assertThat(r.accepted()).isTrue();
            LlmTables.saveDraft(store, "r1", VKEY, r.json());
            try (var rs = store.connection().createStatement().executeQuery("SELECT status, reviewer FROM llm_draft")) {
                rs.next();
                assertThat(rs.getString(1)).isEqualTo("RASCUNHO");
                assertThat(rs.getString(2)).isNull();
            }
            assertThatThrownBy(() -> LlmTables.review(store, "r1", VKEY, " ", true, null)).isInstanceOf(IllegalArgumentException.class);
            assertThat(LlmTables.review(store, "r1", "GRCh38:1:1:A:G", "Ana", true, null)).isFalse();
            assertThat(LlmTables.review(store, "r1", VKEY, "Ana", true, "texto final")).isTrue();
            try (var rs = store.connection().createStatement().executeQuery("SELECT status, reviewer, edited_text FROM llm_draft")) {
                rs.next();
                assertThat(rs.getString(1)).isEqualTo("REVISADO");
                assertThat(rs.getString(2)).isEqualTo("Ana");
                assertThat(rs.getString(3)).isEqualTo("texto final");
            }
        }
    }

    @Test void agenteNaoReferenciaOBanco() throws Exception {
        String src = Files.readString(Path.of("src/main/java/massa/llm/agent/AcmgDraftAgent.java"));
        assertThat(src).doesNotContain("MassaStore").doesNotContain("java.sql.Connection");
    }
}
