package massa.source.file;

import static org.assertj.core.api.Assertions.assertThat;

import htsjdk.samtools.SAMSequenceDictionary;
import htsjdk.samtools.SAMSequenceRecord;
import htsjdk.variant.variantcontext.Allele;
import htsjdk.variant.variantcontext.VariantContext;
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
import massa.core.AnnotationValue;
import massa.core.AnnotationValue.Status;
import massa.core.FastaReference;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.core.VariantNormalizer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Mini-ClinVar sobre src/test/resources/ref/mini.fa (contig 1 = GGGCACACACAGGG).
 */
class ClinvarSourceTest {
    @TempDir static Path dir;
    static Path vcf;

    private static VariantContext rec(int pos, String ref, List<String> alts, String sig, String rev, String id) {
        List<Allele> alleles = new java.util.ArrayList<>();
        alleles.add(Allele.create(ref, true));
        for (String a : alts) alleles.add(Allele.create(a));
        return new VariantContextBuilder("t", "1", pos, pos + ref.length() - 1, alleles)
                .attribute("CLNSIG", sig).attribute("CLNREVSTAT", rev)
                .attribute("CLNDN", "Doenca_" + id).attribute("ALLELEID", id).attribute("GENEINFO", "GENE" + id + ":1")
                .make();
    }

    @BeforeAll
    static void writeMiniClinvar() {
        vcf = dir.resolve("clinvar.vcf.gz");
        SAMSequenceDictionary dict = new SAMSequenceDictionary(List.of(new SAMSequenceRecord("1", 14)));
        VCFHeader h = new VCFHeader();
        h.addMetaDataLine(new VCFHeaderLine("fileDate", "20261102"));
        for (String k : List.of("CLNSIG", "CLNREVSTAT", "CLNDN", "GENEINFO")) {
            h.addMetaDataLine(new VCFInfoHeaderLine(k, VCFHeaderLineCount.UNBOUNDED, VCFHeaderLineType.String, k));
        }
        h.addMetaDataLine(new VCFInfoHeaderLine("ALLELEID", 1, VCFHeaderLineType.Integer, "ALLELEID"));
        h.setSequenceDictionary(dict);
        try (VariantContextWriter w = new VariantContextWriterBuilder()
                .setOutputPath(vcf).setReferenceDictionary(dict).setOption(Options.INDEX_ON_THE_FLY).build()) {
            w.writeHeader(h);
            w.add(rec(2, "G", List.of("A"), "Pathogenic", "criteria_provided,_multiple_submitters,_no_conflicts", "1"));
            // delecao de um CA escrita a direita (posicao 9); normalizada fica 1:3:GCA:G
            w.add(rec(9, "ACA", List.of("A"), "Likely_pathogenic", "criteria_provided,_single_submitter", "2"));
            w.add(rec(13, "G", List.of("A", "T"), "Uncertain_significance", "no_assertion_criteria_provided", "3"));
            w.add(rec(14, "G", List.of("C"), "Benign", "reviewed_by_expert_panel", "4"));
        }
    }

    @Test
    void anotaCincoChaves() throws Exception {
        Path fa = Path.of(ClinvarSourceTest.class.getResource("/ref/mini.fa").toURI());
        try (FastaReference ref = new FastaReference(fa);
             ClinvarSource src = new ClinvarSource(vcf, GenomeBuild.GRCH38, new VariantNormalizer(ref))) {
            VariantKey snv = VariantKey.parse("GRCh38:1:2:G:A");
            VariantKey del = VariantKey.parse("GRCh38:1:3:GCA:G");
            VariantKey multi = VariantKey.parse("GRCh38:1:13:G:T");
            VariantKey benign = VariantKey.parse("GRCh38:1:14:G:C");
            VariantKey none = VariantKey.parse("GRCh38:1:5:A:T");
            Map<VariantKey, Map<String, AnnotationValue>> r = src.annotate(List.of(benign, snv, none, del, multi));

            assertThat(r.keySet()).containsExactly(benign, snv, none, del, multi);
            assertThat(r.get(snv).get("clinvar.clnsig").render()).isEqualTo("Pathogenic");
            assertThat(r.get(snv).get("clinvar.stars").render()).isEqualTo("2");
            assertThat(r.get(del).get("clinvar.allele_id").render()).isEqualTo("2");
            assertThat(r.get(multi).get("clinvar.clnsig").render()).isEqualTo("Uncertain_significance");
            assertThat(r.get(benign).get("clinvar.stars").render()).isEqualTo("3");
            assertThat(r.get(none).values()).allMatch(v -> v.status() == Status.ABSENT);
            assertThat(src.info().version()).isEqualTo("20261102");
            assertThat(src.info().date()).hasToString("2026-11-02");
        }
    }

    @Test
    void snvsNaMesmaPosicao() throws Exception {
        Path fa = Path.of(ClinvarSourceTest.class.getResource("/ref/mini.fa").toURI());
        try (FastaReference ref = new FastaReference(fa);
             ClinvarSource src = new ClinvarSource(vcf, GenomeBuild.GRCH38, new VariantNormalizer(ref))) {
            assertThat(src.snvsAt(VariantKey.parse("GRCh38:1:13:G:C")))
                    .extracting(massa.prioritize.acmg.ClinvarLookup.Neighbor::alt).containsExactly("A", "T");
            assertThat(src.snvsAt(VariantKey.parse("GRCh38:1:2:G:C"))).singleElement().satisfies(n -> {
                assertThat(n.pathogenic()).isTrue();
                assertThat(n.stars()).isEqualTo(2);
            });
            assertThat(src.snvsAt(VariantKey.parse("GRCh38:1:9:A:G"))).isEmpty(); // so a delecao comeca ali
        }
    }

    @Test
    void estrelas() {
        assertThat(ClinvarSource.stars("practice_guideline")).isEqualTo(4);
        assertThat(ClinvarSource.stars("criteria_provided,_conflicting_classifications")).isEqualTo(1);
        assertThat(ClinvarSource.stars("no_assertion_criteria_provided")).isZero();
    }
}
