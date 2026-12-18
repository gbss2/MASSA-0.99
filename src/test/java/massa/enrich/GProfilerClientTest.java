package massa.enrich;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import massa.source.api.FakeHttp;
import org.junit.jupiter.api.Test;

class GProfilerClientTest {
    static final List<String> GENES = List.of("SNAP25", "GAPDH", "SYT1", "STX1A");

    @Test void leResultadosDaFixture() throws Exception {
        FakeHttp h = new FakeHttp();
        String fixture = FakeHttp.resource("/fixtures/gprofiler/profile.json");
        h.postHandler = b -> fixture;
        List<EnrichmentResult> r = new GProfilerClient(h).profile(GENES, List.of());
        assertThat(r).hasSize(2);
        EnrichmentResult go = r.get(0);
        assertThat(go.collection()).isEqualTo("gprofiler:GO:BP");
        assertThat(go.termId()).isEqualTo("GO:0007268");
        assertThat(go.genes()).containsExactly("SNAP25", "SYT1", "STX1A");
        assertThat(go.q()).isEqualTo(0.0021);
        assertThat(go.ratio()).isCloseTo((3.0 / 4) / (40.0 / 2000), within(1e-12));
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
