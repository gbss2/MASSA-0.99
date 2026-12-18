package massa.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import massa.llm.FakeLlmClient;
import massa.source.SourceRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WebCurateTest {
    static final String TOKEN = "00112233445566778899aabbccddeeff";
    @TempDir Path dir;
    WebServer server;
    int port;
    final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();

    void up(FakeLlmClient llmOrNull) throws Exception {
        Path hpo = Files.createDirectories(dir.resolve("data/hpo/GRCh38"));
        Files.copy(Path.of(getClass().getResource("/hpo/mini.obo").toURI()), hpo.resolve("hp.obo"));
        server = new WebServer(new RunService(dir.resolve("work"), dir.resolve("data"), null, new SourceRegistry()), TOKEN);
        if (llmOrNull != null) server.llmFactory(() -> llmOrNull);
        port = server.start(0);
    }

    @AfterEach void down() { if (server != null) server.close(); }

    HttpResponse<String> curate(String json) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/hpo/curate"))
                .header(WebServer.TOKEN_HEADER, TOKEN).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test void propoeTermosComModeloLocal() throws Exception {
        up(new FakeLlmClient(true, "{\"terms\":[{\"hpo_id\":\"HP:0001250\",\"label\":\"x\",\"evidence_span\":\"seizures\",\"negated\":false}]}"));
        var r = curate("{\"assembly\":\"GRCh38\",\"text\":\"Paciente ficticio com seizures.\"}");
        assertThat(r.statusCode()).isEqualTo(200);
        var j = new ObjectMapper().readTree(r.body());
        assertThat(j.get("terms").get(0).get("hpo_id").asText()).isEqualTo("HP:0001250");
        assertThat(j.get("terms").get(0).get("label").asText()).isEqualTo("Seizure");
        assertThat(Files.exists(dir.resolve("work/llm-audit.duckdb"))).isTrue();
    }

    @Test void modeloExternoEDesligadoSaoRecusados() throws Exception {
        up(new FakeLlmClient(false, "{\"terms\":[]}"));
        assertThat(curate("{\"assembly\":\"GRCh38\",\"text\":\"seizures\"}").statusCode()).isEqualTo(403);
        assertThat(curate("{\"assembly\":\"GRCh38\",\"text\":\"\"}").statusCode()).isEqualTo(400);
        server.close();
        server = null;
        Files.walk(dir.resolve("data")).sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        up(null); // configuracao padrao: llm.enabled=false
        var r = curate("{\"assembly\":\"GRCh38\",\"text\":\"seizures\"}");
        assertThat(r.statusCode()).isEqualTo(409);
        assertThat(r.body()).contains("Agentes de IA desligados");
    }
}
