package massa.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import massa.source.AccessMode;
import massa.source.FakeSource;
import massa.source.SourceRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WebStaticTest {
    static final String TOKEN = "fedcba9876543210fedcba9876543210";
    @TempDir Path dir;
    WebServer server;
    int port;
    final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
    final ObjectMapper om = new ObjectMapper();

    @BeforeEach void up() throws Exception {
        SourceRegistry reg = new SourceRegistry().register("fake", AccessMode.FILE, c -> new FakeSource(Map.of(), List.of("fake.x")));
        Path fa = Path.of(getClass().getResource("/ref/mini.fa").toURI());
        server = new WebServer(new RunService(dir.resolve("work"), dir.resolve("data"), fa, reg), TOKEN);
        port = server.start(0);
    }

    @AfterEach void down() { server.close(); }

    HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header(WebServer.TOKEN_HEADER, TOKEN).build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test void paginaInicialTemOAvisoEArquivosSaoServidosDoJar() throws Exception {
        var r = get("/");
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.body()).contains("somente para pesquisa; nao validado para uso diagnostico");
        assertThat(r.headers().firstValue("Content-Security-Policy").orElse("")).contains("default-src 'self'");
        var js = get("/app.js");
        assertThat(js.headers().firstValue("Content-Type").orElse("")).startsWith("text/javascript");
        assertThat(get("/app.css").statusCode()).isEqualTo(200);
    }

    @Test void appJsNaoUsaInnerHtmlEvalNemArmazenamentoLocal() throws Exception {
        String js;
        try (InputStream in = getClass().getResourceAsStream("/massa/web/app.js")) {
            js = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertThat(js).doesNotContain("innerHTML").doesNotContain("outerHTML").doesNotContain("eval(")
                .doesNotContain("localStorage").doesNotContain("sessionStorage").doesNotContain("insertAdjacentHTML");
        String html;
        try (InputStream in = getClass().getResourceAsStream("/massa/web/index.html")) {
            html = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertThat(html).doesNotContain("https://").doesNotContain("<script>");
    }

    @Test void configPadraoEConfigInvalidaRecusada() throws Exception {
        var cfg = om.readTree(get("/api/config").body());
        assertThat(cfg.get("max_af").asDouble()).isEqualTo(0.01);
        assertThat(cfg.get("weights").has("phenotype")).isTrue();
        Path y = dir.resolve("c.yaml");
        WebConfig.writeYaml("{\"max_af\":0.001,\"impacts\":[\"HIGH\"],\"weights\":{\"acmg\":0.5}}", y);
        assertThat(Files.readString(y)).contains("max_af: 0.001").contains("acmg: 0.5");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> WebConfig.writeYaml("{\"max_af\":2}", y))
                .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> WebConfig.writeYaml("{\"weights\":{\"sorte\":1}}", y))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void eventosSseTerminamComDone() throws Exception {
        Path vcf = Path.of(getClass().getResource("/vcf/mini.vcf").toURI());
        String b = "----massa" + System.nanoTime();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        String cfg = "{\"max_af\":0.05}";
        for (Map.Entry<String, String> f : Map.of("assembly", "GRCh38", "sources", "fake", "config", cfg).entrySet()) {
            body.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"" + f.getKey() + "\"\r\n\r\n" + f.getValue() + "\r\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
        body.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"input\"; filename=\"x.vcf\"\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        body.write(Files.readAllBytes(vcf));
        body.write(("\r\n--" + b + "--\r\n").getBytes(StandardCharsets.UTF_8));
        var r = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/runs"))
                .header(WebServer.TOKEN_HEADER, TOKEN).header("Content-Type", "multipart/form-data; boundary=" + b)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(201);
        String id = om.readTree(r.body()).get("id").asText();
        assertThat(dir.resolve("work").resolve(id).resolve("config.yaml")).exists();
        var sse = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/runs/" + id + "/events"))
                .header(WebServer.TOKEN_HEADER, TOKEN).header("Accept", "text/event-stream").build(), HttpResponse.BodyHandlers.ofInputStream());
        assertThat(sse.statusCode()).isEqualTo(200);
        assertThat(sse.headers().firstValue("Content-Type").orElse("")).startsWith("text/event-stream");
        List<String> events = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(sse.body(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.startsWith("event:")) events.add(line.substring(6).trim());
                if (line.startsWith("data:") && events.contains("done")) {
                    assertThat(line).contains("\"status\":\"DONE\"");
                    break;
                }
            }
        }
        assertThat(events).contains("done");
    }
}
