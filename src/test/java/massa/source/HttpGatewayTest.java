package massa.source;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HttpGatewayTest {
    private WireMockServer wm;

    @BeforeEach void start() {
        wm = new WireMockServer(wireMockConfig().dynamicPort().bindAddress("127.0.0.1"));
        wm.start();
    }

    @AfterEach void stop() { wm.stop(); }

    private URI uri(String path) { return URI.create("http://127.0.0.1:" + wm.port() + path); }

    private HttpGateway gateway(int rps, int attempts) {
        return new HttpGateway(Map.of(), new HostPolicy(rps, attempts, Duration.ofSeconds(5)), Duration.ofMillis(50));
    }

    @Test void repeteEm503AteDarCerto() throws Exception {
        wm.stubFor(get("/r").inScenario("s").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(503)).willSetStateTo("2"));
        wm.stubFor(get("/r").inScenario("s").whenScenarioStateIs("2")
                .willReturn(aResponse().withStatus(503)).willSetStateTo("3"));
        wm.stubFor(get("/r").inScenario("s").whenScenarioStateIs("3")
                .willReturn(aResponse().withStatus(200).withBody("ok")));
        assertThat(gateway(10, 4).get(uri("/r"))).isEqualTo("ok");
        wm.verify(3, getRequestedFor(urlPathEqualTo("/r")));
    }

    @Test void naoRepeteEm404() {
        wm.stubFor(get(urlPathEqualTo("/x")).willReturn(aResponse().withStatus(404)));
        assertThatThrownBy(() -> gateway(10, 4).get(uri("/x?api_key=SEGREDO")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("HTTP 404")
                .hasMessageNotContaining("SEGREDO");
        wm.verify(1, getRequestedFor(urlPathEqualTo("/x")));
    }

    @Test void respeitaOLimiteDeTaxa() throws Exception {
        wm.stubFor(get("/t").willReturn(aResponse().withStatus(200).withBody("ok")));
        HttpGateway g = gateway(5, 1);
        long t0 = System.nanoTime();
        for (int i = 0; i < 20; i++) g.get(uri("/t"));
        assertThat(Duration.ofNanos(System.nanoTime() - t0)).isGreaterThanOrEqualTo(Duration.ofSeconds(3));
    }

    @Test void circuitoAbreAposCincoFalhas() {
        wm.stubFor(get("/f").willReturn(aResponse().withStatus(500)));
        HttpGateway g = gateway(100, 1);
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> g.get(uri("/f"))).isInstanceOf(IOException.class);
        }
        assertThatThrownBy(() -> g.get(uri("/f"))).isInstanceOf(IOException.class).hasMessageContaining("circuito aberto");
        wm.verify(5, getRequestedFor(urlPathEqualTo("/f")));
    }

    @Test void politicasPadrao() {
        assertThat(HttpGateway.defaults()).containsKeys("api.ncbi.nlm.nih.gov", "rest.ensembl.org", "biit.cs.ut.ee");
    }
}
