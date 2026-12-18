package massa.io;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import massa.core.FastaReference;
import massa.core.GenomeBuild;
import massa.core.VariantNormalizer;
import massa.store.VariantRow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VcfInputTest {
    static Path res(String p) throws Exception {
        return Path.of(VcfInputTest.class.getResource(p).toURI());
    }

    static List<VariantRow> read(VcfInput in) {
        List<VariantRow> rows = new ArrayList<>();
        in.iterator().forEachRemaining(rows::add);
        return rows;
    }

    @Test
    void leOMiniVcf() throws Exception {
        try (FastaReference ref = new FastaReference(res("/ref/mini.fa"));
             VcfInput in = new VcfInput(res("/vcf/mini.vcf"), null, new VariantNormalizer(ref), null)) {
            List<VariantRow> rows = read(in);
            assertThat(in.build()).isEqualTo(GenomeBuild.GRCH38);
            assertThat(rows).hasSize(8);
            assertThat(rows).extracting(r -> r.key().toString()).contains("GRCh38:1:3:GCA:G", "GRCh38:1:5:A:AT",
                    "GRCh38:1:12:GG:AT", "GRCh38:1:14:G:C");
            VariantRow t = rows.stream().filter(r -> r.key().toString().equals("GRCh38:1:4:C:T")).findFirst().orElseThrow();
            VariantRow g = rows.stream().filter(r -> r.key().toString().equals("GRCh38:1:4:C:G")).findFirst().orElseThrow();
            assertThat(t.genotype()).isEqualTo("1/.");
            assertThat(g.genotype()).isEqualTo("./1");
            assertThat(rows.get(0).filter()).isEqualTo("LowQual");
            assertThat(rows.get(1).inputId()).isEqualTo("rs1");
            assertThat(rows.get(1).filter()).isEqualTo("PASS");
            assertThat(rows.get(1).qual()).isEqualTo(50.0);
            assertThat(rows).filteredOn(r -> r.key().alt().equals("AT") && r.key().pos() == 5)
                    .extracting(VariantRow::genotype).containsExactly("1|1");
            assertThat(in.stats().skippedSymbolic).isEqualTo(2);
            assertThat(in.stats().skippedContig).isEqualTo(1);
            assertThat(in.stats().rows).isEqualTo(8);
        }
    }

    @Test
    void buildDivergenteOuAusente(@TempDir Path dir) throws Exception {
        VariantNormalizer n = new VariantNormalizer(null);
        assertThatThrownBy(() -> new VcfInput(res("/vcf/mini.vcf"), GenomeBuild.GRCH37, n, null))
                .hasMessageContaining("Build declarado (GRCh37) difere do cabecalho (GRCh38)");
        Path noBuild = dir.resolve("sem.vcf");
        Files.writeString(noBuild, "##fileformat=VCFv4.2\n#CHROM\tPOS\tID\tREF\tALT\tQUAL\tFILTER\tINFO\n1\t2\t.\tG\tA\t.\t.\t.\n");
        assertThatThrownBy(() -> new VcfInput(noBuild, null, n, null)).hasMessage("Informe --assembly");
        try (VcfInput in = new VcfInput(noBuild, GenomeBuild.GRCH38, n, null)) {
            assertThat(read(in)).hasSize(1);
        }
        Path wrongLen = dir.resolve("len.vcf");
        Files.writeString(wrongLen, "##fileformat=VCFv4.2\n##contig=<ID=1,length=249250621>\n#CHROM\tPOS\tID\tREF\tALT\tQUAL\tFILTER\tINFO\n");
        assertThatThrownBy(() -> new VcfInput(wrongLen, GenomeBuild.GRCH38, n, null)).hasMessageContaining("comprimento");
    }
}
