package massa.llm.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import massa.llm.FakeLlmClient;
import massa.llm.GuardedLlmClient;
import massa.llm.LlmAudit;
import massa.llm.PayloadGuard;
import massa.llm.tools.HpoSearchTool;
import massa.prioritize.hpo.HpoOntology;
import massa.store.MassaStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HpoCurationAgentTest {
    @TempDir Path dir;
    // texto ficticio, escrito para o teste
    static final String TEXT = "Crianca com seizures desde os 2 anos. Nega intellectual disability. Visao normal.";

    HpoOntology ontology() throws Exception {
        return HpoOntology.read(Path.of(getClass().getResource("/hpo/mini.obo").toURI()));
    }

    GuardedLlmClient client(FakeLlmClient f) {
        return new GuardedLlmClient(f, new PayloadGuard(s -> false, s -> false, List.of(), List.of()));
    }

    @Test void buscaLexicalUsaNomeESinonimoSemObsoletos() throws Exception {
        var c = new HpoSearchTool(ontology()).candidates(TEXT, 40);
        assertThat(c).extracting(HpoSearchTool.Candidate::id).contains("HP:0001250", "HP:0001249").doesNotContain("HP:0000999");
        assertThat(c.get(0).score()).isEqualTo(1.0);
    }

    @Test void idForaDosCandidatosESpanInexistenteSaoDescartadosENegadoFicaAParte() throws Exception {
        try (MassaStore store = MassaStore.open(dir.resolve("a.duckdb"))) {
            FakeLlmClient llm = new FakeLlmClient(true, "{\"terms\":["
                    + "{\"hpo_id\":\"HP:0001250\",\"label\":\"Seizure\",\"evidence_span\":\"Seizures desde os 2 anos\",\"negated\":false},"
                    + "{\"hpo_id\":\"HP:0001249\",\"label\":\"ID\",\"evidence_span\":\"intellectual disability\",\"negated\":true},"
                    + "{\"hpo_id\":\"HP:0000478\",\"label\":\"Eye\",\"evidence_span\":\"Visao normal\",\"negated\":false},"
                    + "{\"hpo_id\":\"HP:0001250\",\"label\":\"Seizure\",\"evidence_span\":\"convulsoes febris\",\"negated\":false}]}");
            var r = new HpoCurationAgent(client(llm), new LlmAudit(store), ontology(), 256).propose("r1", TEXT);
            assertThat(r.accepted()).isTrue();
            assertThat(r.terms()).extracting(HpoCurationAgent.Term::hpoId).containsExactly("HP:0001250");
            assertThat(r.terms().get(0).label()).isEqualTo("Seizure");
            assertThat(r.negated()).extracting(HpoCurationAgent.Term::hpoId).containsExactly("HP:0001249");
            assertThat(r.discarded()).isEqualTo(2); // HP:0000478 nao e candidato; span inexistente
            try (var rs = store.connection().createStatement().executeQuery(
                    "SELECT prompt_text, prompt_chars, response_text FROM llm_audit")) {
                rs.next();
                assertThat(rs.getString(1)).isNull();
                assertThat(rs.getInt(2)).isGreaterThan(TEXT.length());
                assertThat(rs.getString(3)).contains("HP:0001250");
            }
        }
    }

    @Test void clienteExternoEErro() throws Exception {
        try (MassaStore store = MassaStore.open(dir.resolve("b.duckdb"))) {
            FakeLlmClient llm = new FakeLlmClient(false, "{\"terms\":[]}");
            assertThatThrownBy(() -> new HpoCurationAgent(client(llm), new LlmAudit(store), ontology(), 256).propose("r1", TEXT))
                    .isInstanceOf(IllegalStateException.class).hasMessage(HpoCurationAgent.LOCAL_ONLY);
            assertThat(llm.requests()).isEmpty();
        }
    }
}
