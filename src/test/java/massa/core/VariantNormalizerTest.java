package massa.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class VariantNormalizerTest {
    private static final GenomeBuild B = GenomeBuild.GRCH38;
    private static FastaReference fasta;
    private static VariantNormalizer n;

    @BeforeAll static void abrir() throws Exception {
        fasta = new FastaReference(Path.of(VariantNormalizerTest.class.getResource("/ref/mini.fa").toURI()));
        n = new VariantNormalizer(fasta);
    }

    @AfterAll static void fechar() { fasta.close(); }

    private static String k(int pos, String ref, String alt) { return n.normalize(B, "1", pos, ref, alt).toString(); }

    @Test void delecaoEmRepeticao() { assertThat(k(8, "CAC", "C")).isEqualTo("GRCh38:1:3:GCA:G"); }
    @Test void insercaoEmRepeticao() { assertThat(k(6, "C", "CAC")).isEqualTo("GRCh38:1:3:G:GCA"); }
    @Test void mnvComBasesComuns() { assertThat(k(4, "CAC", "CGC")).isEqualTo("GRCh38:1:5:A:G"); }
    @Test void mnvSemBasesComuns() { assertThat(k(4, "CA", "TG")).isEqualTo("GRCh38:1:4:CA:TG"); }
    @Test void snvInalterado() { assertThat(k(5, "A", "G")).isEqualTo("GRCh38:1:5:A:G"); }

    @Test void divideMultialelico() {
        assertThat(n.split(B, "1", 4, "C", List.of("T", "*", "<DEL>", "G")))
            .extracting(VariantKey::toString).containsExactly("GRCh38:1:4:C:T", "GRCh38:1:4:C:G");
    }

    @Test void semReferenciaPedeReferencia() {
        VariantNormalizer semRef = new VariantNormalizer(null);
        assertThatThrownBy(() -> semRef.normalize(B, "1", 8, "CAC", "C")).isInstanceOf(NeedsReferenceException.class);
        assertThat(semRef.normalize(B, "1", 5, "A", "G").toString()).isEqualTo("GRCh38:1:5:A:G");
    }

    @Test void refQueNaoConfere() {
        assertThatThrownBy(() -> k(5, "T", "G")).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("REF nao confere com a referencia");
    }

    @Test void spdiSemAncora() {
        // delecao de "AC" depois da base 7 (0-based 7 = 1-based 8): normaliza para a forma mais a esquerda
        assertThat(n.fromSpdi(B, Spdi.parse("NC_000001.11:7:CA:")).toString()).isEqualTo("GRCh38:1:3:GCA:G");
        assertThat(n.fromSpdi(B, Spdi.parse("NC_000001.11:4:A:G")).toString()).isEqualTo("GRCh38:1:5:A:G");
    }
}
