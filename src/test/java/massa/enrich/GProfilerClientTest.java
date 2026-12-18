package massa.enrich;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import massa.source.api.FakeHttp;
import org.junit.jupiter.api.Test;

class GProfilerClientTest {
    static final List<String> GENES = List.of("CASQ2", "CASQ1", "GSTO1", "DMD", "GSTM2");

    /** profile.json e a resposta real (18/12/2026) da consulta da ficha M5-T11, reduzida a 6 termos. */
    @Test void leResultadosDaFixtureReal() throws Exception {
        FakeHttp h = new FakeHttp();
        String fixture = FakeHttp.resource("/fixtures/gprofiler/profile.json");
        h.postHandler = b -> fixture;
        List<EnrichmentResult> r = new GProfilerClient(h).profile(GENES, List.of());
        assertThat(r).hasSize(6);
        EnrichmentResult go = r.get(0);
        assertThat(go.collection()).isEqualTo("gprofiler:GO:BP");
        assertThat(go.termId()).isEqualTo("GO:0014809");
        assertThat(go.genes()).containsExactly("CASQ1", "GSTO1", "DMD", "GSTM2");
        assertThat(go.q()).isCloseTo(6.515544757714594E-13, within(1e-20));
        assertThat(go.ratio()).isCloseTo((4.0 / 5) / (5.0 / 20972), within(1e-9));
        assertThat(r.get(1).genes()).hasSize(5);
    }

    /** Um simbolo que nao mapeia sai de ensgs; os genes do termo seguem os ids, nao a lista enviada. */
    @Test void ordemDosGenesVemDoMapeamento() throws Exception {
        JsonNode resp = new ObjectMapper().readTree("""
                {"meta":{"genes_metadata":{"failed":["XYZ"],"query":{"query_1":{
                 "mapping":{"A1":["ENSG1"],"B2":["ENSG2"]},"ensgs":["ENSG1","ENSG2"]}}}}}""");
        assertThat(GProfilerClient.mappedOrder(resp, List.of("XYZ", "A1", "B2"))).containsExactly("A1", "B2");
        assertThat(GProfilerClient.mappedOrder(new ObjectMapper().readTree("{}"), GENES)).isEqualTo(GENES);
    }

    @Test void universoSoVaiComDomainScopeCustom() throws Exception {
        JsonNode sem = new ObjectMapper().readTree(GProfilerClient.requestBody(GENES, List.of()));
        assertThat(sem.has("domain_scope")).isFalse();
        JsonNode com = new ObjectMapper().readTree(GProfilerClient.requestBody(GENES, List.of("A", "B")));
        assertThat(com.path("domain_scope").asText()).isEqualTo("custom");
        assertThat(com.path(GProfilerClient.BACKGROUND_FIELD)).hasSize(2);
        assertThat(com.path("organism").asText()).isEqualTo("hsapiens");
    }
}
