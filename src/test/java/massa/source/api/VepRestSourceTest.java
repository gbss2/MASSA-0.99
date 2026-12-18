package massa.source.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.AnnotationValue.Status;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.source.SourceException;
import org.junit.jupiter.api.Test;

class VepRestSourceTest {
    static final String INFO = "https://rest.ensembl.org/info/data?content-type=application/json";

    static FakeHttp http(boolean dropUnknown) throws Exception {
        FakeHttp h = new FakeHttp();
        h.gets.put(INFO, FakeHttp.resource("/fixtures/vep/info.json"));
        h.postHandler = FakeHttp.vepEcho(FakeHttp.resource("/fixtures/vep/batch3.json"), dropUnknown);
        return h;
    }

    @Test
    void anotaTresVariantes() throws Exception {
        VariantKey apoe = VariantKey.parse("GRCh38:19:44908684:T:C");
        VariantKey intron = VariantKey.parse("GRCh38:1:230817770:G:A");
        VariantKey cftr = VariantKey.parse("GRCh38:7:117559590:ATCT:A");
        VariantKey none = VariantKey.parse("GRCh38:2:1000:A:G");
        VepRestSource s = new VepRestSource(http(true), GenomeBuild.GRCH38);
        assertThat(s.info().version()).isEqualTo("e116");
        Map<VariantKey, Map<String, AnnotationValue>> r = s.annotate(List.of(apoe, intron, cftr, none));
        assertThat(r.get(apoe).get("vep.gene").value()).isEqualTo("APOE");
        assertThat(r.get(apoe).get("vep.transcript").value()).isEqualTo("ENST00000252486"); // MANE, nao o primeiro
        assertThat(r.get(apoe).get("vep.hgvsp").value()).endsWith("p.Cys130Arg");
        assertThat(r.get(apoe).get("vep.protein_pos").value()).isEqualTo("130");
        // dois canonicos: o do gene vizinho (upstream) vem antes; fica o que tem a consequencia mais grave
        assertThat(r.get(intron).get("vep.transcript").value()).isEqualTo("ENST00000789895");
        assertThat(r.get(intron).get("vep.consequence").value()).isEqualTo("intron_variant&non_coding_transcript_variant");
        assertThat(r.get(intron).get("vep.gene").status()).isEqualTo(Status.ABSENT); // lncRNA sem simbolo
        assertThat(r.get(intron).get("vep.hgvsp").status()).isEqualTo(Status.ABSENT);
        assertThat(r.get(cftr).get("vep.consequence").value()).isEqualTo("inframe_deletion");
        assertThat(r.get(cftr).get("vep.all_transcripts_json").value()).startsWith("[{");
        assertThat(r.get(none).values()).allSatisfy(v -> {
            assertThat(v.status()).isEqualTo(Status.ERROR);
            assertThat(v.value()).isEqualTo("sem resposta do VEP");
        });
        assertThat(r.get(apoe)).containsOnlyKeys(s.fields());
    }

    @Test
    void semTranscritoCamposAusentes() throws Exception {
        VepRestSource s = new VepRestSource(http(false), GenomeBuild.GRCH38);
        Map<String, AnnotationValue> m = s.annotate(List.of(VariantKey.parse("GRCh38:2:1000:A:G"))).values().iterator().next();
        assertThat(m.get("vep.most_severe").value()).isEqualTo("intergenic_variant");
        assertThat(m.get("vep.gene").status()).isEqualTo(Status.ABSENT);
    }

    @Test
    void loteDe450GeraTresPosts() throws Exception {
        FakeHttp h = http(false);
        VepRestSource s = new VepRestSource(h, GenomeBuild.GRCH38);
        List<VariantKey> keys = new ArrayList<>();
        for (int i = 1; i <= 450; i++) keys.add(new VariantKey(GenomeBuild.GRCH38, "3", 1000 + i, "A", "G"));
        assertThat(s.annotate(keys)).hasSize(450);
        assertThat(h.posts).hasSize(3);
        assertThat(h.posts.get(0)).contains("\"mane\":1").doesNotContain("0/1");
    }

    @Test
    void versaoIndisponivelFalha() {
        assertThatThrownBy(() -> new VepRestSource(new FakeHttp(), GenomeBuild.GRCH38)).isInstanceOf(SourceException.class);
    }
}
