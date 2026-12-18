package massa.source.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.AnnotationValue.Status;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import org.junit.jupiter.api.Test;

class MyVariantSourceTest {
    static FakeHttp http() throws Exception {
        FakeHttp h = new FakeHttp();
        h.gets.put("https://myvariant.info/v1/metadata?assembly=hg38", FakeHttp.resource("/fixtures/myvariant/metadata.json"));
        ObjectMapper m = new ObjectMapper();
        Map<String, JsonNode> known = new HashMap<>();
        for (JsonNode n : m.readTree(FakeHttp.resource("/fixtures/myvariant/batch.json"))) known.put(n.get("query").asText(), n);
        h.postHandler = body -> {
            String ids = URLDecoder.decode(body.substring(4, body.indexOf("&fields=")), StandardCharsets.UTF_8);
            var out = m.createArrayNode();
            for (String id : ids.split(",")) {
                JsonNode n = known.get(id);
                if (n != null) out.add(n);
                else out.addObject().put("query", id).put("notfound", true);
            }
            return out.toString();
        };
        return h;
    }

    @Test
    void encontradoENaoEncontrado() throws Exception {
        MyVariantSource s = new MyVariantSource(http(), GenomeBuild.GRCH38);
        assertThat(s.info().version()).isEqualTo("gnomad=2.1.1;dbnsfp=4.8a;dbsnp=156");
        VariantKey apoe = VariantKey.parse("GRCh38:19:44908684:T:C");
        VariantKey other = VariantKey.parse("GRCh38:1:230817770:G:A");
        VariantKey nf = VariantKey.parse("GRCh38:1:1:A:T");
        Map<VariantKey, Map<String, AnnotationValue>> r = s.annotate(List.of(apoe, other, nf));
        assertThat(r.get(apoe).get("myvariant.gnomad_genome_af").value()).isEqualTo("0.157101");
        assertThat(r.get(apoe).get("myvariant.cadd_phred").value()).isEqualTo("16.6"); // via dbnsfp: o hg38 nao tem cadd.phred
        assertThat(r.get(apoe).get("myvariant.rsid").value()).isEqualTo("rs429358");
        assertThat(r.get(other).get("myvariant.gnomad_exome_af").status()).isEqualTo(Status.ABSENT);
        assertThat(r.get(other).get("myvariant.cadd_phred").status()).isEqualTo(Status.ABSENT);
        assertThat(r.get(other).get("myvariant.rsid").value()).isEqualTo("rs79776210");
        assertThat(r.get(nf).values()).extracting(AnnotationValue::status).containsOnly(Status.ABSENT);
    }

    @Test
    void idsHgvsDosQuatroTipos() {
        assertThat(MyVariantSource.hgvs(VariantKey.parse("GRCh38:19:44908684:T:C"))).isEqualTo("chr19:g.44908684T>C");
        assertThat(MyVariantSource.hgvs(VariantKey.parse("GRCh38:7:117559590:ATCT:A"))).isEqualTo("chr7:g.117559591_117559593del");
        assertThat(MyVariantSource.hgvs(VariantKey.parse("GRCh38:1:100:AC:A"))).isEqualTo("chr1:g.101del");
        assertThat(MyVariantSource.hgvs(VariantKey.parse("GRCh38:1:100:A:AGT"))).isEqualTo("chr1:g.100_101insGT");
        assertThat(MyVariantSource.hgvs(VariantKey.parse("GRCh38:1:100:GG:AT"))).isEqualTo("chr1:g.100_101delinsAT");
        assertThat(MyVariantSource.hgvs(VariantKey.parse("GRCh38:MT:3243:A:G"))).isEqualTo("chrMT:g.3243A>G");
    }

    @Test
    void loteDe1500GeraDoisPosts() throws Exception {
        FakeHttp h = http();
        MyVariantSource s = new MyVariantSource(h, GenomeBuild.GRCH38);
        List<VariantKey> keys = new java.util.ArrayList<>();
        for (int i = 1; i <= 1500; i++) keys.add(new VariantKey(GenomeBuild.GRCH38, "2", i, "A", "G"));
        assertThat(s.annotate(keys)).hasSize(1500);
        assertThat(h.posts).hasSize(2);
    }
}
