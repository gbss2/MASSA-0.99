package massa.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import massa.core.AnnotationValue;
import massa.core.VariantKey;
import massa.source.AccessMode;
import massa.source.FakeSource;
import massa.source.SourceRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WebServerTest {
    static final String TOKEN = "0123456789abcdef0123456789abcdef";
    @TempDir Path dir;
    final CountDownLatch gate = new CountDownLatch(1);
    WebServer server;
    int port;
    final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
    final ObjectMapper om = new ObjectMapper();

    /** Fonte que espera o teste liberar, para manter a execucao RUNNING. */
    final class SlowSource extends FakeSource {
        SlowSource() { super(Map.of(), List.of("slow.x")); }

        @Override public Map<VariantKey, Map<String, AnnotationValue>> annotate(List<VariantKey> batch) {
            try {
                gate.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return super.annotate(batch);
        }
    }

    @BeforeEach void up() throws Exception {
        SourceRegistry reg = new SourceRegistry()
                .register("fake", AccessMode.FILE, c -> new FakeSource(Map.of(), List.of("fake.x")))
                .register("slow", AccessMode.FILE, c -> new SlowSource());
        Path fa = Path.of(getClass().getResource("/ref/mini.fa").toURI());
        server = new WebServer(new RunService(dir.resolve("work"), dir.resolve("data"), fa, reg), TOKEN);
        port = server.start(0);
    }

    @AfterEach void down() {
        gate.countDown();
        server.close();
    }

    HttpRequest.Builder req(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).header(WebServer.TOKEN_HEADER, TOKEN);
    }

    HttpResponse<String> submit(String sources) throws Exception {
        Path vcf = Path.of(getClass().getResource("/vcf/mini.vcf").toURI());
        String b = "----massa" + System.nanoTime();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (Map.Entry<String, String> f : Map.of("assembly", "GRCh38", "sources", sources, "input_type", "vcf").entrySet()) {
            body.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"" + f.getKey() + "\"\r\n\r\n" + f.getValue() + "\r\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
        body.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"input\"; filename=\"../../etc/paciente.vcf\"\r\n"
                + "Content-Type: text/plain\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(Files.readAllBytes(vcf));
        body.write(("\r\n--" + b + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return http.send(req("/api/runs").header("Content-Type", "multipart/form-data; boundary=" + b)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(), HttpResponse.BodyHandlers.ofString());
    }

    JsonNode waitState(String id, String state) throws Exception {
        JsonNode n = null;
        for (int i = 0; i < 300; i++) {
            n = om.readTree(http.send(req("/api/runs/" + id).build(), HttpResponse.BodyHandlers.ofString()).body());
            if (n.path("state").asText().equals(state)) return n;
            Thread.sleep(100);
        }
        throw new AssertionError("estado esperado " + state + ", ultimo: " + n);
    }

    @Test void semTokenDa401() throws Exception {
        var r = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/runs")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(401);
        var errado = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/runs"))
                .header(WebServer.TOKEN_HEADER, "f".repeat(32)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(errado.statusCode()).isEqualTo(401);
    }

    @Test void hostOuOriginErradoDa403() throws Exception {
        assertThat(raw("GET /api/runs HTTP/1.1\r\nHost: evil.example:" + port + "\r\n" + WebServer.TOKEN_HEADER + ": " + TOKEN
                + "\r\nConnection: close\r\n\r\n")).startsWith("HTTP/1.1 403");
        var r = http.send(req("/api/runs").header("Origin", "https://evil.example").build(), HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(403);
        var ok = http.send(req("/api/runs").build(), HttpResponse.BodyHandlers.ofString());
        assertThat(ok.statusCode()).isEqualTo(200);
    }

    @Test void submissaoDoMiniVcfChegaADone() throws Exception {
        var r = submit("fake");
        assertThat(r.statusCode()).isEqualTo(201);
        String id = om.readTree(r.body()).get("id").asText();
        JsonNode done = waitState(id, "DONE");
        assertThat(done.get("variants").asLong()).isEqualTo(8);
        assertThat(done.get("input_name").asText()).isEqualTo("paciente.vcf");
        Path runDir = dir.resolve("work").resolve(id);
        assertThat(runDir.resolve("input/input.vcf")).exists();
        assertThat(runDir.resolve("massa.duckdb")).exists();
        assertThat(runDir.resolve("out/massa.tsv")).exists();
        var list = om.readTree(http.send(req("/api/runs").build(), HttpResponse.BodyHandlers.ofString()).body());
        assertThat(list).hasSize(1);
    }

    @Test void variantesPaginadasEDetalhePelaApi() throws Exception {
        String id = om.readTree(submit("fake").body()).get("id").asText();
        waitState(id, "DONE");
        var page = http.send(req("/api/runs/" + id + "/variants?size=5&sort=chrom_pos").build(), HttpResponse.BodyHandlers.ofString());
        assertThat(page.statusCode()).isEqualTo(200);
        JsonNode p = om.readTree(page.body());
        assertThat(p.get("total").asLong()).isEqualTo(8);
        assertThat(p.get("rows")).hasSize(5);
        assertThat(http.send(req("/api/runs/" + id + "/variants?sort=xyz").build(), HttpResponse.BodyHandlers.ofString())
                .statusCode()).isEqualTo(400);
        String vkey = p.get("rows").get(0).get("vkey").asText();
        String enc = java.net.URLEncoder.encode(vkey, StandardCharsets.UTF_8);
        var det = http.send(req("/api/runs/" + id + "/variants/" + enc).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(det.statusCode()).isEqualTo(200);
        assertThat(om.readTree(det.body()).get("vkey").asText()).isEqualTo(vkey);
        assertThat(http.send(req("/api/runs/" + id + "/variants/GRCh38%3A1%3A999%3AA%3AG").build(), HttpResponse.BodyHandlers.ofString())
                .statusCode()).isEqualTo(404);
    }

    @Test void segundaSubmissaoDuranteExecucaoDa409() throws Exception {
        var first = submit("slow");
        assertThat(first.statusCode()).isEqualTo(201);
        String id = om.readTree(first.body()).get("id").asText();
        waitState(id, "RUNNING");
        assertThat(submit("fake").statusCode()).isEqualTo(409);
        gate.countDown();
        waitState(id, "DONE");
        assertThat(dir.resolve("work").toFile().list()).hasSize(1);
    }

    @Test void deleteApagaODiretorio() throws Exception {
        String id = om.readTree(submit("fake").body()).get("id").asText();
        waitState(id, "DONE");
        Path runDir = dir.resolve("work").resolve(id);
        assertThat(runDir).exists();
        var del = http.send(req("/api/runs/" + id).DELETE().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(del.statusCode()).isEqualTo(204);
        assertThat(runDir).doesNotExist();
        assertThat(http.send(req("/api/runs/" + id).build(), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(404);
        assertThat(http.send(req("/api/runs/nao-e-id").build(), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(400);
    }

    @Test void paginaInicialGravaCookieEFontesListadas() throws Exception {
        var r = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/?token=" + TOKEN)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(302);
        String cookie = r.headers().firstValue("Set-Cookie").orElseThrow();
        assertThat(cookie).contains("HttpOnly").contains("SameSite=Strict");
        var src = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/sources"))
                .header("Cookie", WebServer.TOKEN_COOKIE + "=" + TOKEN).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(src.statusCode()).isEqualTo(200);
        assertThat(om.readTree(src.body()).findValuesAsText("name")).contains("fake", "slow");
    }

    private String raw(String request) throws IOException {
        try (Socket s = new Socket("127.0.0.1", port)) {
            OutputStream o = s.getOutputStream();
            o.write(request.getBytes(StandardCharsets.US_ASCII));
            o.flush();
            InputStream in = s.getInputStream();
            return new String(in.readAllBytes(), StandardCharsets.US_ASCII);
        }
    }
}
