package massa.io.out;

import static org.assertj.core.api.Assertions.assertThat;

import htsjdk.variant.variantcontext.VariantContext;
import htsjdk.variant.vcf.VCFFileReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import massa.store.MassaStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VcfOutputTest {
    @Test
    void escreveEReabre(@TempDir Path dir) throws Exception {
        Path out = dir.resolve("saida.vcf.gz");
        try (MassaStore s = OutputFixture.open(dir)) {
            VcfOutput.write(s, OutputFixture.create(s), out);
        }
        assertThat(dir.resolve("saida.vcf.gz.tbi")).exists();
        try (VCFFileReader r = new VCFFileReader(out, true)) {
            assertThat(r.getFileHeader().getInfoHeaderLine("MASSA_CLINVAR_CLNSIG").getDescription()).contains("source=clinvar 20261102");
            assertThat(r.getFileHeader().getOtherHeaderLine("MASSA_build").getValue()).isEqualTo("GRCh38");
            List<VariantContext> vs = new ArrayList<>();
            r.iterator().forEachRemaining(vs::add);
            assertThat(vs).extracting(VariantContext::getContig).containsExactly("1", "2", "X");
            VariantContext b = vs.get(0);
            VariantContext a = vs.get(1);
            VariantContext c = vs.get(2);
            assertThat(a.getAttributeAsString("MASSA_CLINVAR_CLNSIG", null)).isEqualTo("Pathogenic%3B_drug_response");
            assertThat(InfoEncoding.decode(a.getAttributeAsString("MASSA_CLINVAR_CONDITION", null))).isEqualTo("a_b;c=d,e%f");
            assertThat(a.getAttributeAsString("MASSA_ID", null)).isEqualTo("rs1");
            assertThat(a.getPhredScaledQual()).isEqualTo(30.0);
            assertThat(b.hasAttribute("MASSA_CLINVAR_CLNSIG")).isFalse();
            assertThat(b.getAttributeAsString("MASSA_FILTER_IN", null)).isEqualTo("LowQual%3Bq10");
            assertThat(c.getAttributeAsString("MASSA_CLINVAR_CLNSIG", null)).isEqualTo("NQ");
            assertThat(c.getAttributeAsString("MASSA_CLINVAR_CONDITION", null)).isEqualTo("ERR");
            assertThat(c.getAttributeAsString("MASSA_KEY", null)).isEqualTo("GRCh38:X:5:G:GA");
            assertThat(c.isFiltered()).isFalse();
        }
        assertThat(new String(new java.util.zip.GZIPInputStream(Files.newInputStream(out)).readAllBytes()))
                .startsWith("##fileformat=VCFv4.2").doesNotContain("=.;").doesNotContain("=.\t");
    }

    @Test
    void codificacaoIdaEVolta() {
        String enc = InfoEncoding.encode("a b;c=d,e%f");
        assertThat(enc).isEqualTo("a_b%3Bc%3Dd%2Ce%25f");
        assertThat(InfoEncoding.decode(enc)).isEqualTo("a_b;c=d,e%f"); // o espaco vira '_' e nao volta
        assertThat(InfoEncoding.decode(InfoEncoding.encode("%3B"))).isEqualTo("%3B");
    }
}
