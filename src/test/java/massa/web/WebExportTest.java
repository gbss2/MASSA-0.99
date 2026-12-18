package massa.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import massa.source.AccessMode;
import massa.source.FakeSource;
import massa.source.SourceRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WebExportTest {
    static final String TOKEN = "00112233445566778899aabbccddeeff";
    @TempDir Path dir;
    WebServer server;
    int port;
    final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
    final ObjectMapper om = new ObjectMapper();

    void up(boolean withFasta) throws Exception {
        up(withFasta ? Path.of(getClass().getResource("/ref/mini.fa").toURI()) : null);
    }

    void up(Path fastaOrNull) throws Exception {
        SourceRegistry reg = new SourceRegistry().register("fake", AccessMode.FILE, c -> new FakeSource(Map.of(), List.of("fake.x")));
        server = new WebServer(new RunService(dir.resolve("work"), dir.resolve("data"), fastaOrNull, reg), TOKEN);
        port = server.start(0);
    }

    @AfterEach void down() { if (server != null) server.close(); }

    HttpRequest.Builder req(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).header(WebServer.TOKEN_HEADER, TOKEN);
    }

    String runMiniVcf() throws Exception {
        Path vcf = Path.of(getClass().getResource("/vcf/mini.vcf").toURI());
        String b = "----massa" + System.nanoTime();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (Map.Entry<String, String> f : Map.of("assembly", "GRCh38", "sources", "fake").entrySet()) {
            body.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"" + f.getKey() + "\"\r\n\r\n" + f.getValue() + "\r\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
        body.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"input\"; filename=\"x.vcf\"\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(Files.readAllBytes(vcf));
        body.write(("\r\n--" + b + "--\r\n").getBytes(StandardCharsets.UTF_8));
        var r = http.send(req("/api/runs").header("Content-Type", "multipart/form-data; boundary=" + b)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(), HttpResponse.BodyHandlers.ofString());
        String id = om.readTree(r.body()).get("id").asText();
        for (int i = 0; i < 300; i++) {
            var n = om.readTree(http.send(req("/api/runs/" + id).build(), HttpResponse.BodyHandlers.ofString()).body());
            if (n.path("state").asText().equals("DONE")) return id;
            Thread.sleep(100);
        }
        throw new AssertionError("execucao nao terminou");
    }

    @Test void exportacaoDevolveOTipoCertoParaCadaFormato() throws Exception {
        up(true);
        String id = runMiniVcf();
        Map<String, String> types = Map.of("tsv", "text/tab-separated-values", "html", "text/html", "jsonl", "application/x-ndjson",
                "parquet", "application/vnd.apache.parquet", "vcf", "application/gzip");
        for (Map.Entry<String, String> e : types.entrySet()) {
            var r = http.send(req("/api/runs/" + id + "/export?format=" + e.getKey()).build(), HttpResponse.BodyHandlers.ofByteArray());
            assertThat(r.statusCode()).as(e.getKey()).isEqualTo(200);
            assertThat(r.headers().firstValue("Content-Type").orElse("")).as(e.getKey()).startsWith(e.getValue());
            assertThat(r.headers().firstValue("Content-Disposition").orElse(""))
                    .isEqualTo("attachment; filename=\"massa-" + id + "." + Exports.extension(e.getKey()) + "\"");
            assertThat(r.body().length).isPositive();
        }
        assertThat(http.send(req("/api/runs/" + id + "/export?format=exe").build(), HttpResponse.BodyHandlers.ofString())
                .statusCode()).isEqualTo(400);
        var enr = http.send(req("/api/runs/" + id + "/enrichment").build(), HttpResponse.BodyHandlers.ofString());
        assertThat(enr.statusCode()).isEqualTo(200);
        assertThat(om.readTree(enr.body()).isArray()).isTrue();
        var track = http.send(req("/api/runs/" + id + "/track/massa.vcf.gz.tbi").build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(track.statusCode()).isEqualTo(200);
        assertThat(http.send(req("/api/runs/" + id + "/track/..%2Fmassa.duckdb").build(), HttpResponse.BodyHandlers.ofString())
                .statusCode()).isEqualTo(404);
    }

    @Test void revisaoDeRascunhoValidaAcaoERevisor() throws Exception {
        up(false);
        String id = runMiniVcf();
        String base = "/api/runs/" + id + "/variants/GRCh38:1:3:G:A/draft";
        java.util.function.Function<String, Integer> post = json -> {
            try {
                return http.send(req(base + "/review").header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString()).statusCode();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        assertThat(post.apply("{\"reviewer\":\"Ana\",\"action\":\"apagar\"}")).isEqualTo(400);
        assertThat(post.apply("{\"reviewer\":\"\",\"action\":\"approve\"}")).isEqualTo(400);
        assertThat(post.apply("{\"reviewer\":\"Ana\",\"action\":\"approve\"}")).isEqualTo(404);
        // gerar rascunho com a configuracao padrao: agentes desligados
        var g = http.send(req(base).POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(g.statusCode()).isEqualTo(409);
        assertThat(g.body()).contains("Agentes de IA desligados");
    }

    @Test void referenciaAtendeRangeCom206() throws Exception {
        // FASTA sintetica de 1 contig com 600 bases em linhas de 60 (mini.fa tem so 18 bytes)
        String seq = "ACGT".repeat(150);
        StringBuilder fasta = new StringBuilder(">1\n");
        for (int i = 0; i < seq.length(); i += 60) fasta.append(seq, i, i + 60).append('\n');
        Path fa = Files.writeString(dir.resolve("ref.fa"), fasta);
        Files.writeString(dir.resolve("ref.fa.fai"), "1\t600\t3\t60\t61\n");
        up(fa);
        var r = http.send(req("/api/reference/genome.fa").header("Range", "bytes=0-99").build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(r.statusCode()).isEqualTo(206);
        assertThat(r.body()).hasSize(100);
        byte[] expected = java.util.Arrays.copyOf(Files.readAllBytes(fa), 100);
        assertThat(r.body()).isEqualTo(expected);
        assertThat(r.headers().firstValue("Content-Range").orElse("")).startsWith("bytes 0-99/");
        var tail = http.send(req("/api/reference/genome.fa").header("Range", "bytes=-10").build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(tail.statusCode()).isEqualTo(206);
        assertThat(tail.body()).hasSize(10);
        var fora = http.send(req("/api/reference/genome.fa").header("Range", "bytes=5000-").build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(fora.statusCode()).isEqualTo(416);
        var inteiro = http.send(req("/api/reference/genome.fa").build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(inteiro.statusCode()).isEqualTo(200);
        assertThat(inteiro.body()).isEqualTo(Files.readAllBytes(fa));
        assertThat(http.send(req("/api/reference/genome.fa.fai").build(), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
        assertThat(http.send(req("/api/reference/outro.fa").build(), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(404);
    }

    @Test void semFastaARotaDeReferenciaDa404() throws Exception {
        up(false);
        assertThat(http.send(req("/api/reference/genome.fa").build(), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(404);
        var info = om.readTree(http.send(req("/api/info").build(), HttpResponse.BodyHandlers.ofString()).body());
        assertThat(info.get("fasta").asBoolean()).isFalse();
        assertThat(info.get("igv").asBoolean()).isFalse();
    }
}
