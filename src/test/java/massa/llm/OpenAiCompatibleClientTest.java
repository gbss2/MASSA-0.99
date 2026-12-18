package massa.llm;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import massa.source.HostPolicy;
import massa.source.HttpGateway;
import org.junit.jupiter.api.Test;

class OpenAiCompatibleClientTest {
    @Test void enviaTemperaturaZeroEChaveSoNoCabecalho() throws Exception {
        WireMockServer wm = new WireMockServer(wireMockConfig().dynamicPort().bindAddress("127.0.0.1"));
        wm.start();
        try {
            wm.stubFor(post("/v1/chat/completions").willReturn(aResponse().withHeader("Content-Type", "application/json")
                    .withBody("{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"{\\\"claims\\\":[]}\"}}],"
                            + "\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":5}}")));
            var gw = new HttpGateway(Map.of(), new HostPolicy(10, 1, Duration.ofSeconds(5)));
            var client = new OpenAiCompatibleClient(gw, URI.create("http://127.0.0.1:" + wm.port() + "/v1"), "modelo-x", "segredo");
            LlmResponse r = client.complete(new LlmRequest("sis", "usr", "{\"type\":\"object\"}", 64));
            assertThat(r.text()).isEqualTo("{\"claims\":[]}");
            assertThat(r.inputTokens()).isEqualTo(12);
            assertThat(r.outputTokens()).isEqualTo(5);
            wm.verify(postRequestedFor(urlPathEqualTo("/v1/chat/completions"))
                    .withHeader("Authorization", equalTo("Bearer segredo"))
                    .withRequestBody(equalToJson("{\"model\":\"modelo-x\",\"temperature\":0,\"max_tokens\":64,"
                            + "\"response_format\":{\"type\":\"json_object\"}}", true, true)));
            String body = wm.getAllServeEvents().get(0).getRequest().getBodyAsString();
            assertThat(body).doesNotContain("segredo").contains("\"role\":\"system\"").contains("usr");
            assertThat(client.isLocal()).isTrue();
            assertThat(client.modelId()).isEqualTo("modelo-x");
        } finally {
            wm.stop();
        }
    }

    @Test void isLocalReconheceTresUrls() {
        var gw = new HttpGateway(Map.of(), new HostPolicy(1, 1, Duration.ofSeconds(1)));
        assertThat(new OpenAiCompatibleClient(gw, URI.create("http://127.0.0.1:11434/v1"), "m", null).isLocal()).isTrue();
        assertThat(new OpenAiCompatibleClient(gw, URI.create("http://localhost:8080/v1"), "m", null).isLocal()).isTrue();
        assertThat(new OpenAiCompatibleClient(gw, URI.create("https://api.exemplo.org/v1"), "m", "k").isLocal()).isFalse();
        assertThatThrownBy(() -> new OpenAiCompatibleClient(gw, URI.create("http" + "://api.exemplo.org/v1"), "m", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OpenAiCompatibleClient(gw, URI.create("http://127.0.0.1:1/v1"), "", null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
