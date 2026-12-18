package massa.source.file;

import static org.assertj.core.api.Assertions.assertThat;

import htsjdk.samtools.SAMSequenceDictionary;
import htsjdk.samtools.SAMSequenceRecord;
import htsjdk.variant.variantcontext.Allele;
import htsjdk.variant.variantcontext.VariantContextBuilder;
import htsjdk.variant.variantcontext.writer.Options;
import htsjdk.variant.variantcontext.writer.VariantContextWriter;
import htsjdk.variant.variantcontext.writer.VariantContextWriterBuilder;
import htsjdk.variant.vcf.VCFHeader;
import htsjdk.variant.vcf.VCFHeaderLine;
import htsjdk.variant.vcf.VCFHeaderLineCount;
import htsjdk.variant.vcf.VCFHeaderLineType;
import htsjdk.variant.vcf.VCFInfoHeaderLine;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import massa.cli.Main;
import massa.core.AnnotationValue;
import massa.core.AnnotationValue.Status;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.core.VariantNormalizer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class GnomadSourceTest {
    static void write(Path out, String contig, int pos, String ref, List<String> alts, List<Double> af) {
        SAMSequenceDictionary dict = new SAMSequenceDictionary(List.of(new SAMSequenceRecord(contig, 1_000_000)));
        VCFHeader h = new VCFHeader();
        h.addMetaDataLine(new VCFHeaderLine("gnomAD_version", "v4.1-teste"));
        h.addMetaDataLine(new VCFInfoHeaderLine("AF", VCFHeaderLineCount.A, VCFHeaderLineType.Float, "AF"));
        h.addMetaDataLine(new VCFInfoHeaderLine("AC", VCFHeaderLineCount.A, VCFHeaderLineType.Integer, "AC"));
        h.addMetaDataLine(new VCFInfoHeaderLine("AN", 1, VCFHeaderLineType.Integer, "AN"));
        h.addMetaDataLine(new VCFInfoHeaderLine("AF_grpmax", VCFHeaderLineCount.A, VCFHeaderLineType.Float, "AF_grpmax"));
        h.addMetaDataLine(new VCFInfoHeaderLine("grpmax", VCFHeaderLineCount.A, VCFHeaderLineType.String, "grpmax"));
        h.setSequenceDictionary(dict);
        try (VariantContextWriter w = new VariantContextWriterBuilder().setOutputPath(out).setReferenceDictionary(dict)
                .setOption(Options.INDEX_ON_THE_FLY).build()) {
            w.writeHeader(h);
            List<Allele> alleles = new java.util.ArrayList<>(List.of(Allele.create(ref, true)));
            for (String a : alts) alleles.add(Allele.create(a));
            w.add(new VariantContextBuilder("t", contig, pos, pos, alleles)
                    .attribute("AF", af).attribute("AC", List.of(3, 1)).attribute("AN", 1000)
                    .attribute("AF_grpmax", List.of(0.01, 0.002)).attribute("grpmax", List.of("afr", "nfe")).make());
        }
    }

    @Test
    void tresEstados(@TempDir Path dir) throws Exception {
        write(dir.resolve("x.chr1.vcf.gz"), "chr1", 100, "A", List.of("G", "T"), List.of(0.003, 0.001));
        write(dir.resolve("x.chr2.vcf.gz"), "chr2", 200, "C", List.of("T", "G"), List.of(0.5, 0.1));
        try (GnomadSource s = new GnomadSource(dir, GenomeBuild.GRCH38, new VariantNormalizer(null))) {
            assertThat(s.info().version()).isEqualTo("v4.1-teste");
            VariantKey present = VariantKey.parse("GRCh38:1:100:A:T");
            VariantKey absent = VariantKey.parse("GRCh38:2:200:C:A");
            VariantKey nq = VariantKey.parse("GRCh38:3:10:G:A");
            Map<VariantKey, Map<String, AnnotationValue>> r = s.annotate(List.of(present, absent, nq));
            assertThat(Double.parseDouble(r.get(present).get("gnomad.af").value())).isEqualTo(0.001); // texto como no arquivo
            assertThat(r.get(present).get("gnomad.ac").value()).isEqualTo("1");
            assertThat(Double.parseDouble(r.get(present).get("gnomad.af_grpmax").value())).isEqualTo(0.002);
            assertThat(r.get(present).get("gnomad.grpmax").value()).isEqualTo("nfe");
            assertThat(r.get(present).get("gnomad.filter").value()).isEqualTo("PASS");
            assertThat(r.get(present).get("gnomad.covered").value()).isEqualTo("true");
            assertThat(r.get(present).get("gnomad.nhomalt").status()).isEqualTo(Status.ABSENT);
            assertThat(r.get(absent).values()).extracting(AnnotationValue::status).containsOnly(Status.ABSENT);
            assertThat(r.get(nq).values()).extracting(AnnotationValue::status).containsOnly(Status.NOT_QUERIED);
            assertThat(r.get(present).keySet()).isEqualTo(Set.copyOf(GnomadSource.FIELDS));
            assertThat(s.openFiles()).isEqualTo(2);
        }
    }

    @Test
    void downloadImprimeAjudaESai3(@TempDir Path dir) {
        assertThat(new CommandLine(new Main()).execute("data", "download", "gnomad", "--dir", dir.toString())).isEqualTo(3);
    }
}
