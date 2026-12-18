package massa.llm.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Os tres arquivos de casos existem com 10 linhas validas cada (criterio do M7-T07). */
class EvalCasesFormatTest {
    @TempDir Path tmp;

    static Path res(String n) throws Exception {
        return Path.of(EvalCasesFormatTest.class.getResource("/llm-eval/" + n).toURI());
    }

    @Test
    void dezCasosValidosPorAgente() throws Exception {
        assertThat(EvalCases.literature(res("literature.jsonl"))).hasSize(10);
        assertThat(EvalCases.hpo(res("hpo.jsonl"))).hasSize(10);
        assertThat(EvalCases.acmg(res("acmg.jsonl"))).hasSize(10);
    }

    @Test
    void textosHpoSaoMarcadosComoFicticios() throws Exception {
        assertThat(EvalCases.hpo(res("hpo.jsonl"))).allSatisfy(c ->
                assertThat(c.text()).containsAnyOf("Fictitious case", "Caso ficticio"));
    }

    @Test
    void linhaInvalidaDizONumero() throws Exception {
        Path f = tmp.resolve("x.jsonl");
        Files.writeString(f, "{\"text\":\"a\",\"expected_ids\":[\"HP:0001250\"]}\n{\"text\":\"b\",\"expected_ids\":[\"HP:12\"]}\n");
        assertThatThrownBy(() -> EvalCases.hpo(f)).hasMessageContaining("linha 2").hasMessageContaining("HP:12");
        Files.writeString(f, "{\"evidence_json\":{\"vkey\":\"GRCh38:1:1:A:G\",\"gene\":\"X1\",\"consequence\":\"c\","
                + "\"suggested_label\":\"Benign\",\"evidences\":[{\"code\":\"BA1\",\"state\":\"NOT_MET\"}]},\"expected_codes\":[\"BA1\"]}\n");
        assertThatThrownBy(() -> EvalCases.acmg(f)).hasMessageContaining("BA1");
        Files.writeString(f, "nao e json\n");
        assertThatThrownBy(() -> EvalCases.literature(f)).hasMessageContaining("linha 1");
    }
}
