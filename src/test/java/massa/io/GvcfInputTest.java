package massa.io;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import htsjdk.samtools.util.BlockCompressedOutputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import massa.core.VariantNormalizer;
import massa.store.VariantRow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GvcfInputTest {
    @Test
    void pulaBlocosDeReferencia() throws Exception {
        try (VcfInput in = new VcfInput(VcfInputTest.res("/vcf/mini.g.vcf"), null, new VariantNormalizer(null), null)) {
            List<VariantRow> rows = VcfInputTest.read(in);
            assertThat(rows).extracting(r -> r.key().toString()).containsExactly("GRCh38:1:2:G:A", "GRCh38:1:10:C:T");
            assertThat(rows).extracting(VariantRow::genotype).containsExactly("0/1", "1/1");
            assertThat(in.stats().refBlocks).isEqualTo(3);
            assertThat(in.stats().skippedSymbolic).isZero();
        }
    }

    @Test
    void bcf22TemMensagemClara(@TempDir Path dir) throws Exception {
        Path bcf = dir.resolve("x.bcf");
        byte[] text = "##fileformat=VCFv4.2\n#CHROM\tPOS\tID\tREF\tALT\tQUAL\tFILTER\tINFO\n\0".getBytes(StandardCharsets.US_ASCII);
        try (OutputStream out = new BlockCompressedOutputStream(bcf.toFile())) {
            out.write(new byte[] {'B', 'C', 'F', 2, 2});
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(text.length).array());
            out.write(text);
        }
        assertThatThrownBy(() -> new VcfInput(bcf, null, new VariantNormalizer(null), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("BCF 2.2 nao suportado");
    }
}
