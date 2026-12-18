package massa.source.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import massa.core.AnnotationValue;
import massa.core.AnnotationValue.Status;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.data.DataCatalog;
import massa.data.TabixIndexer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AlphaMissenseSourceTest {
    @TempDir Path tmp;

    /** gzip comum (nao BGZF), como pode chegar do download; o indexador recomprime. */
    static Path write(Path dir, String name, String body) throws Exception {
        Path gz = dir.resolve(name);
        try (OutputStream o = new GZIPOutputStream(Files.newOutputStream(gz))) {
            o.write(body.getBytes(StandardCharsets.UTF_8));
        }
        return gz;
    }

    @Test
    void presenteAusenteEIndelNaoConsultado() throws Exception {
        Path gz = write(tmp, "am.tsv.gz", """
                # Copyright 2023 DeepMind
                #CHROM\tPOS\tREF\tALT\tgenome\tuniprot_id\ttranscript_id\tprotein_variant\tam_pathogenicity\tam_class
                chr1\t69094\tG\tA\thg38\tQ8NH21\tENST00000335137.4\tV2M\t0.2937\tlikely_benign
                chr1\t69094\tG\tT\thg38\tQ8NH21\tENST00000335137.4\tV2L\t0.2205\tlikely_benign
                chr1\t69094\tG\tT\thg38\tQ8NH21\tENST00000999999.1\tV2L\t0.6100\tlikely_pathogenic
                """);
        TabixIndexer.ensureIndexed(gz, DataCatalog.tabix("alphamissense").orElseThrow());
        assertThat(TabixIndexer.tbi(gz)).exists();
        try (AlphaMissenseSource s = new AlphaMissenseSource(gz, GenomeBuild.GRCH38)) {
            VariantKey a = VariantKey.parse("GRCh38:1:69094:G:A");
            VariantKey t = VariantKey.parse("GRCh38:1:69094:G:T");
            VariantKey c = VariantKey.parse("GRCh38:1:69094:G:C");
            VariantKey del = VariantKey.parse("GRCh38:1:69093:AG:A");
            Map<VariantKey, Map<String, AnnotationValue>> r = s.annotate(List.of(a, t, c, del));
            assertThat(r.get(a).get("alphamissense.score").value()).isEqualTo("0.2937");
            assertThat(r.get(t).get("alphamissense.score").value()).isEqualTo("0.6100");
            assertThat(r.get(t).get("alphamissense.transcript").value()).isEqualTo("ENST00000999999.1");
            assertThat(r.get(t).get("alphamissense.class").value()).isEqualTo("likely_pathogenic");
            assertThat(r.get(c).values()).extracting(AnnotationValue::status).containsOnly(Status.ABSENT);
            assertThat(r.get(del).values()).extracting(AnnotationValue::status).containsOnly(Status.NOT_QUERIED);
        }
    }
}
