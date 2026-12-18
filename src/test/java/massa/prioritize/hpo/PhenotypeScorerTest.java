package massa.prioritize.hpo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** 6 termos ativos (mais 1 obsoleto) e 3 genes: GENEA convulsao, GENEB deficiencia intelectual, GENEC olho. */
class PhenotypeScorerTest {
    static HpoOntology onto;
    static PhenotypeScorer scorer;

    @BeforeAll static void load() throws Exception {
        onto = HpoOntology.read(Path.of(PhenotypeScorerTest.class.getResource("/hpo/mini.obo").toURI()));
        HpoAnnotations ann = HpoAnnotations.read(
                Path.of(PhenotypeScorerTest.class.getResource("/hpo/genes_to_phenotype-mini.txt").toURI()));
        scorer = new PhenotypeScorer(onto, ann);
    }

    @Test void leOntologia() {
        assertThat(onto.size()).isEqualTo(7);
        assertThat(onto.ancestors("HP:0001250")).containsExactlyInAnyOrder("HP:0001250", "HP:0000707", "HP:0000118", "HP:0000001");
        assertThat(onto.resolve("HP:0002279")).isEqualTo("HP:0001250");
    }

    @Test void termoIdenticoDa1() {
        assertThat(scorer.score(List.of("HP:0001250"), "GENEA")).isEqualTo(1.0);
        assertThat(scorer.score(List.of("HP:0002279"), "genea")).isEqualTo(1.0); // alt_id e caixa do simbolo
    }

    @Test void termoIrmaoFicaEntreZeroEUm() {
        assertThat(scorer.score(List.of("HP:0001250"), "GENEB")).isStrictlyBetween(0.0, 1.0);
        assertThat(scorer.score(List.of("HP:0001250"), "GENEC")).isZero(); // so a raiz em comum
    }

    @Test void geneSemAnotacaoFicaAusente() {
        assertThat(scorer.score(List.of("HP:0001250"), "GENEZ")).isNull();
    }

    @Test void termoInexistenteOuObsoletoEErro() {
        assertThatThrownBy(() -> scorer.resolve(List.of("HP:9999999"))).hasMessageContaining("inexistente");
        assertThatThrownBy(() -> scorer.resolve(List.of("HP:0000999"))).hasMessageContaining("obsoleto");
    }
}
