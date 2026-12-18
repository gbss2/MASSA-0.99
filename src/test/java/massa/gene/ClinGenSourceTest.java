package massa.gene;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.AnnotationValue.Status;
import massa.core.VariantKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** CSVs sinteticos no formato dos downloads do ClinGen. */
class ClinGenSourceTest {
    @TempDir Path tmp;

    static Path res(String n) throws Exception {
        return Path.of(ClinGenSourceTest.class.getResource("/clingen/" + n).toURI());
    }

    @Test
    void melhorValidadeMoiEHaplo() throws Exception {
        ClinGenSource s = new ClinGenSource(res("gene_validity.csv"), res("dosage.csv"));
        VariantKey a = VariantKey.parse("GRCh38:1:10:A:G");
        VariantKey b = VariantKey.parse("GRCh38:1:20:A:G");
        VariantKey c = VariantKey.parse("GRCh38:1:30:A:G");
        VariantKey x = VariantKey.parse("GRCh38:1:40:A:G");
        VariantKey nq = VariantKey.parse("GRCh38:1:50:A:G");
        Map<VariantKey, Map<String, AnnotationValue>> r = s.derive(List.of(a, b, c, x, nq), Map.of(
                a, Map.of("vep.gene", AnnotationValue.present("GENEA")),
                b, Map.of("vep.gene", AnnotationValue.present("GENEB")),
                c, Map.of("vep.gene", AnnotationValue.present("GENEC")),
                x, Map.of("vep.gene", AnnotationValue.present("OUTRO"))));
        assertThat(r.get(a).get("clingen.best_validity").value()).isEqualTo("Definitive");
        assertThat(r.get(a).get("clingen.moi").value()).isEqualTo("AR");
        assertThat(r.get(a).get("clingen.hi_score").value()).isEqualTo("3");
        assertThat(r.get(a).get("clingen.diseases").value()).isEqualTo("doenca sintetica um|doenca sintetica dois, tipo 2");
        assertThat(r.get(b).get("clingen.best_validity").value()).isEqualTo("Disputed");
        assertThat(r.get(b).get("clingen.moi").status()).isEqualTo(Status.ABSENT);
        assertThat(r.get(c).get("clingen.hi_score").value()).isEqualTo("30");
        assertThat(r.get(c).get("clingen.best_validity").status()).isEqualTo(Status.ABSENT);
        assertThat(r.get(x).values()).extracting(AnnotationValue::status).containsOnly(Status.ABSENT);
        assertThat(r.get(nq).values()).extracting(AnnotationValue::status).containsOnly(Status.NOT_QUERIED);
    }

    /** Recorte real (18/12/2026) dos dois CSVs do ClinGen. */
    @Test
    void recorteReal() throws Exception {
        ClinGenSource s = new ClinGenSource(res("real/gene_validity.csv"), res("real/dosage.csv"));
        VariantKey a = VariantKey.parse("GRCh38:1:115700000:A:G");
        VariantKey b = VariantKey.parse("GRCh38:3:38550000:A:G");
        Map<VariantKey, Map<String, AnnotationValue>> r = s.derive(List.of(a, b), Map.of(
                a, Map.of("vep.gene", AnnotationValue.present("CASQ2")),
                b, Map.of("vep.gene", AnnotationValue.present("SCN5A"))));
        assertThat(r.get(a).get("clingen.best_validity").value()).isEqualTo("Definitive");
        assertThat(r.get(a).get("clingen.moi").value()).contains("AR").contains("AD");
        assertThat(r.get(a).get("clingen.hi_score").value()).isEqualTo("30");
        assertThat(r.get(b).get("clingen.best_validity").value()).isEqualTo("Definitive");
        assertThat(r.get(b).get("clingen.hi_score").value()).isEqualTo("3");
        assertThat(r.get(b).get("clingen.diseases").value()).contains("dilated cardiomyopathy 1E");
    }

    @Test
    void colunaFaltando() throws Exception {
        Path bad = tmp.resolve("v.csv");
        Files.writeString(bad, "\"GENE SYMBOL\",\"DISEASE LABEL\"\n\"X\",\"y\"\n");
        assertThatThrownBy(() -> new ClinGenSource(bad, res("dosage.csv"))).hasMessageContaining("MOI");
    }
}
