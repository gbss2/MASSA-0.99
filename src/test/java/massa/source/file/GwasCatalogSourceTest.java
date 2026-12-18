package massa.source.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.AnnotationValue.Status;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.pipeline.AnnotationPipeline;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GwasCatalogSourceTest {
    @TempDir Path tmp;

    @Test
    void porRsidDaEntradaOuDoMyVariant() throws Exception {
        Path tsv = Path.of(getClass().getResource("/gwas/mini.tsv").toURI());
        GwasCatalogSource s = new GwasCatalogSource(tsv);
        VariantKey apoe = VariantKey.parse("GRCh38:19:44908684:T:C");
        VariantKey viaMv = VariantKey.parse("GRCh38:1:10:A:G");
        VariantKey semRs = VariantKey.parse("GRCh38:1:20:A:G");
        VariantKey semAssoc = VariantKey.parse("GRCh38:1:30:A:G");
        Map<VariantKey, Map<String, AnnotationValue>> up = Map.of(
                apoe, Map.of(AnnotationPipeline.INPUT_ID, AnnotationValue.present("rs429358")),
                viaMv, Map.of(AnnotationPipeline.INPUT_ID, AnnotationValue.present("var1"),
                        "myvariant.rsid", AnnotationValue.present("rs1")),
                semAssoc, Map.of("myvariant.rsid", AnnotationValue.present("rs999")));
        Map<VariantKey, Map<String, AnnotationValue>> r = s.derive(List.of(apoe, viaMv, semRs, semAssoc), up);
        assertThat(r.get(apoe).get("gwas.n_associations").value()).isEqualTo("2");
        assertThat(r.get(apoe).get("gwas.traits").value()).isEqualTo("Alzheimer disease|LDL cholesterol");
        assertThat(r.get(apoe).get("gwas.min_pvalue").value()).isEqualTo("2E-300");
        assertThat(r.get(apoe).get("gwas.pmids").value()).isEqualTo("30000001,30000002");
        assertThat(r.get(viaMv).get("gwas.traits").value()).isEqualTo("Height");
        assertThat(r.get(semRs).values()).extracting(AnnotationValue::status).containsOnly(Status.NOT_QUERIED);
        assertThat(r.get(semAssoc).values()).extracting(AnnotationValue::status).containsOnly(Status.ABSENT);
        assertThat(s.info().license()).contains("nao necessariamente do alelo");
    }

    @Test
    void colunaFaltandoListaAsEncontradas() throws Exception {
        Path bad = tmp.resolve("bad.tsv");
        Files.writeString(bad, "PUBMEDID\tSNPS\n1\trs1\n");
        assertThatThrownBy(() -> new GwasCatalogSource(bad)).hasMessageContaining("SNP_ID_CURRENT")
                .hasMessageContaining("PUBMEDID, SNPS");
    }
}
