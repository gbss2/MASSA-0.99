package massa.llm.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import massa.llm.FakeLlmClient;
import massa.llm.LlmAudit;
import massa.llm.agent.AcmgDraftAgent;
import massa.prioritize.hpo.HpoOntology;
import massa.store.MassaStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EvalRunnerTest {
    @TempDir Path dir;

    @Test
    void hpoPrecisaoRevocacaoEDeterminismo() throws Exception {
        HpoOntology onto = HpoOntology.read(Path.of(getClass().getResource("/hpo/mini.obo").toURI()));
        Path cases = Files.writeString(dir.resolve("c.jsonl"),
                "{\"text\":\"Fictitious case. Child with seizures and intellectual disability.\","
                        + "\"expected_ids\":[\"HP:0001250\",\"HP:0001249\"],\"forbidden_ids\":[]}\n");
        String one = "{\"terms\":[{\"hpo_id\":\"HP:0001250\",\"label\":\"Seizure\",\"evidence_span\":\"seizures\",\"negated\":false}]}";
        String two = "{\"terms\":[{\"hpo_id\":\"HP:0001249\",\"label\":\"ID\",\"evidence_span\":\"intellectual disability\",\"negated\":false}]}";
        try (MassaStore store = MassaStore.open(dir.resolve("a.duckdb"))) {
            // 1a rodada: so Seizure (precisao 1, revocacao 0,5); 2a rodada: resposta diferente
            EvalRunner.Report r = new EvalRunner(new FakeLlmClient(true, one, two), new LlmAudit(store), 256)
                    .hpo(EvalCases.hpo(cases), onto);
            assertThat(r.accepted()).isEqualTo(1);
            assertThat(r.metrics()).containsEntry("hpo_precisao", "1.000").containsEntry("hpo_revocacao", "0.500");
            assertThat(r.identicalFraction()).isZero();
            assertThat(r.calls()).isEqualTo(1);
            assertThat(r.meetsCriterion()).isTrue();
            String md = EvalRunner.markdown(r, LocalDate.of(2026, 12, 18), "c.jsonl");
            assertThat(md).contains("## hpo — 2026-12-18").contains("fake-local").contains("(local)").contains("atingido");
        }
    }

    @Test
    void acmgCodigosEsperadosERejeicao() throws Exception {
        Path cases = Files.writeString(dir.resolve("a.jsonl"),
                "{\"evidence_json\":{\"vkey\":\"GRCh38:17:43106487:A:G\",\"gene\":\"BRCA1\",\"consequence\":\"missense_variant\","
                        + "\"suggested_label\":\"Uncertain significance\",\"points\":1,\"evidences\":[{\"code\":\"PM2_Supporting\","
                        + "\"state\":\"APPLIED\",\"points\":1,\"rationale\":\"ficticio\",\"source_ids\":[\"gnomad:4.1\"]}]},"
                        + "\"expected_codes\":[\"PM2_Supporting\"]}\n"
                        + "{\"evidence_json\":{\"vkey\":\"GRCh38:17:43106488:A:G\",\"gene\":\"BRCA1\",\"consequence\":\"missense_variant\","
                        + "\"suggested_label\":\"Uncertain significance\",\"points\":1,\"evidences\":[{\"code\":\"PM2_Supporting\","
                        + "\"state\":\"APPLIED\",\"points\":1,\"rationale\":\"ficticio\",\"source_ids\":[\"gnomad:4.1\"]}]},"
                        + "\"expected_codes\":[\"PM2_Supporting\"]}\n");
        String ok = "{\"summary\":\"Rascunho.\",\"criteria\":[{\"code\":\"PM2_Supporting\",\"justification\":\"curta\",\"source_ids\":[\"gnomad:4.1\"]}]}";
        String bad = "{\"summary\":\"Rascunho.\",\"criteria\":[{\"code\":\"PVS1\",\"justification\":\"curta\",\"source_ids\":[\"gnomad:4.1\"]}]}";
        List<EvalCases.AcmgCase> c = EvalCases.acmg(cases);
        assertThat(c.get(0).input()).isInstanceOf(AcmgDraftAgent.DraftInput.class);
        try (MassaStore store = MassaStore.open(dir.resolve("b.duckdb"))) {
            EvalRunner.Report r = new EvalRunner(new FakeLlmClient(true, ok, bad, ok, ok), new LlmAudit(store), 256).acmg(c);
            assertThat(r.accepted()).isEqualTo(1);
            assertThat(r.metrics()).containsEntry("casos_com_todos_os_codigos_justificados", "0.500");
            assertThat(r.identicalFraction()).isEqualTo(0.5);
            assertThat(r.meetsCriterion()).isFalse();
        }
    }

    /** Com llm.enabled=false (padrao) o comando para com codigo 2; agente desconhecido tambem. */
    @Test
    void cliDesligadoOuAgenteDesconhecido() throws Exception {
        String cases = Path.of(getClass().getResource("/llm-eval/acmg.jsonl").toURI()).toString();
        String audit = dir.resolve("e.duckdb").toString();
        String out = dir.resolve("llm-eval.md").toString();
        assertThat(massa.cli.Main.commandLine().execute("llm-eval", "--agent", "acmg", "--cases", cases,
                "--audit-db", audit, "--out", out)).isEqualTo(2);
        assertThat(massa.cli.Main.commandLine().execute("llm-eval", "--agent", "xyz", "--cases", cases,
                "--audit-db", audit, "--out", out)).isEqualTo(2);
        assertThat(Files.exists(Path.of(out))).isFalse();
    }

    @Test
    void percentilPeloPostoMaisProximo() {
        List<Long> v = List.of(10L, 20L, 30L, 40L, 50L, 60L, 70L, 80L, 90L, 100L);
        assertThat(EvalRunner.percentile(v, 50)).isEqualTo(50);
        assertThat(EvalRunner.percentile(v, 95)).isEqualTo(100);
        assertThat(EvalRunner.percentile(List.of(), 95)).isZero();
    }
}
